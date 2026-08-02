# Spec: 工具调用落库/推送与"模型续问"解耦

## Objective

把"一次工具调用产生了结果"这个业务事实的落库与客户端推送,从"框架要不要把工具结果续问给模型"这个控制流细节上解开。

**现状(问题)**:`PersistingToolCallAdvisor` 不是在监听"工具执行完成",而是挂在 advisor 链上监听"**下一次**模型请求的 instructions 增量"(`persistNewMessages` 比对 `instructions.size()` 与上次记录的 `lastSize`,把新增的 `AssistantMessage(toolCalls)` / `ToolResponseMessage` 落库并发 `ActivitySnapshot`)。也就是说:

- 工具真正跑完的那一刻,什么都不会发生;
- 只有当框架决定"把工具结果拼成新一轮请求再问一次模型"、并把这个请求送进 advisor 链时,上一轮的工具调用才会被落库、卡片才会被推给客户端。

**这是耦合方向错了**:"工具调用+结果已经发生"是一个无条件成立的业务事实,"要不要再问模型"是后续的控制流决策,后者不该是前者的触发信号。

**这个错误已经有可观察的后果**:`@Tool(returnDirect = true)`(Spring AI 官方能力,语义是"工具结果直接作为最终回答,不再问模型")在当前架构下**不可用**——反编译 `ToolCallingAdvisor.lambda$handleToolCallRecursion$4` 确认,`returnDirect` 为真时直接 `Flux.just(...)` 返回,**不会**走 `internalStream`/`chain.nextStream`,`PersistingToolCallAdvisor` 不会被再调用一次。结果是卡片既不落库也不推送,工具返回的原始 JSON 被当作模型的最终回答直接流式吐给用户(一屏裸 JSON,不渲染成卡片)。

**本次目标**:消除这个耦合本身。`returnDirect` 是暴露问题的动机,**不是**本次必须达成的功能目标(见"本次不覆盖")。

验收方式:本人读代码确认触发点已移位、现有 A2UI 卡片端到端行为不回归、`./mvnw test` 通过。

## 背景调研(已核实,不是假设)

**问题成因**
- `PersistingToolCallAdvisor.persistNewMessages`(`PersistingToolCallAdvisor.java:107-145`)靠 `chatClientRequest.prompt().getInstructions()` 与 `persistedSizes` 里的 `lastSize` 做增量比对——它看到的永远是"上一轮"的产物,结构上不可能在工具执行当刻触发。
- `ToolCallingAdvisor` 流式循环里 `returnDirect` 分支确认存在且会跳过续问(bytecode:`ToolExecutionResult.returnDirect()` → `ifeq` → `Flux.just(...)` 直接 return;否则才 `doGetNextInstructionsForToolCallStream` + `internalStream`)。

**toolCallId 不能自己造(关键约束,决定了挂载点选择)**
- OpenAI 兼容协议下,`tool` 角色消息的 `tool_call_id` 必须与模型分配的 `tool_calls[].id` 严格对应,伪造/替换会被网关拒(报 unknown tool_call_id 一类错误);国内各家兼容实现同样有这个校验。因此**任何拿不到真实 toolCallId 的挂载点都不能用来落库**。
- 这直接否掉了"包一层 `ToolCallback`"的方案:`ToolCallback.call(String toolInput, ToolContext toolContext)` 的签名里**没有 toolCallId**(javap 确认),那一层只知道"某个工具被调了、入参是什么",无法知道这次调用的真实 id。

**正确的挂载点:`ToolCallingManager`**
- 接口只有两个方法(javap 确认):
  ```java
  List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options);
  ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse chatResponse);
  ```
  `executeToolCalls` 的入参 `ChatResponse` 里带着**这一轮全部 tool_calls 及其真实 id**,返回的 `ToolExecutionResult.conversationHistory()` 里带着配对的 `ToolResponseMessage`——**真实 id 两侧都有,不需要伪造**。
- 它的调用位置在 `returnDirect` 判断**之前**(bytecode 顺序:`executeToolCalls(...)` → `astore 8` → `ToolExecutionResult.returnDirect()` 判断)。即:不管后续走不走续问,这个方法都已经被调用过了——这正是我们要的"无条件触发"。
- **全项目只有一处工具执行循环**:`OpenAiChatModel` 只调 `resolveToolDefinitions`(1 次,用于向模型声明工具),**从不调 `executeToolCalls`**(grep bytecode 计数为 0)。执行循环只存在于 `ToolCallingAdvisor`,所以装饰这个 manager 是唯一、无歧义的挂载点,不存在"被注册两次"的风险。
- **注入是官方支持的**,不需要反射或魔改:
  - `ToolCallingAdvisor.Builder.toolCallingManager(ToolCallingManager)`(javap 确认)
  - `ChatClient.builder(...)` 有一个 5 参重载,最后一个参数就是 `ToolCallingAdvisor.Builder<?>`(javap 确认)。PocketMind 现在用的是 4 参版本(`AiChatModelFactory.java:118`),换成 5 参即可传入自定义 manager。

**请求级上下文的传递通道**
- `executeToolCalls` 能拿到 `Prompt`,`Prompt.getOptions()` 是 `ToolCallingChatOptions`,它有 `getToolContext()`(javap 确认)。
- `SseReplyService` 已经在用 `.toolContext(resolvedSkillTool.toolContext())` 往里塞数据,通道现成。
- 注意:PocketMind 现在把 userId/sessionUuid/eventSink 走的是 `.advisors(a -> a.param(...))`(落在 `ChatClientRequest.context()` 里,**不在 Prompt 里**),manager 看不到。本次需要把这几个值改走 `toolContext`(见 Decision 3)。

**其它**
- `AiChatService.toSpringAiMessages`(`AiChatService.java:453-504`)成对重建 `AssistantMessage(toolCalls)` + `ToolResponseMessage`,`flushToolGroup` 保证成对 flush——落真实 id 后这套逻辑完全不用动。
- `ObservedToolCallback`(`ObservedToolCallback.java:59-126`)是现成的"执行时刻"钩子先例(现用于 Langfuse 埋点 + `markToolExecutionStarted`),证明执行时刻做事这条路可行;但因为拿不到 toolCallId,它**不适合**承担落库,本次不动它。

## 决策

### Decision 1:落库/推送搬到 `ToolCallingManager` 装饰器

新增 `PersistingToolCallingManager implements ToolCallingManager`,装饰框架默认的 `DefaultToolCallingManager`:

- `resolveToolDefinitions(...)` → 直接委托,不做任何事。
- `executeToolCalls(prompt, chatResponse)`:
  1. 先 `delegate.executeToolCalls(prompt, chatResponse)` 拿到 `ToolExecutionResult`;
  2. 从入参 `chatResponse` 取这一轮的 `tool_calls`(带真实 id),从 `result.conversationHistory()` 取配对的 `ToolResponseMessage`;
  3. 落 `TOOL_CALL` / `TOOL_RESULT` 两类消息(**用真实 toolCallId**);
  4. 用现有的 `tryParseA2uiEnvelope` 判定是不是 A2UI 卡片,是则发 `ActivitySnapshot`,否则发 `ToolCallResult`;
  5. 原样返回 `result`,不改写框架行为。
- 落库/判卡片/发事件的具体逻辑从 `PersistingToolCallAdvisor.persistMessages` 原样搬,**不重写判定规则**(`A2UI_ACTION_KEYS`/`isA2uiMessage`/`toToolCallJson`/`toToolResultJson` 照搬),降低行为漂移风险。

### Decision 2:落真实 toolCallId,不自生成

- 挂载点选 `ToolCallingManager` 的首要原因就是它能拿到真实 id(见背景调研)。落库一律用真实 id。
- 因此跨轮历史重建(`toSpringAiMessages`)、Langfuse trace 与 DB 的 id 对齐,全部保持现状语义,**本次不引入任何 id 相关的新代价**。

### Decision 3:请求级上下文从 advisor param 改走 toolContext

- `userId` / `sessionUuid` / `conversationKey` / `parentUuid` / `eventSink` 改从 `.toolContext(...)` 传入(与现有 skill toolContext 合并),因为 manager 那一层只拿得到 `Prompt`,读不到 `ChatClientRequest.context()`。
- 两个调用点都要改:`SseReplyService`(流式)与 `AiAnalysePollingService`(阻塞 `.call()`)。后者原先也在用 advisor param。
- advisor 删除后 advisor param 那套一并移除,不再两处并存。

### Decision 4:`PersistingToolCallAdvisor` 删除,旁白文本一并搬进 manager

- 原打算"advisor 留着管旁白文本、manager 管工具",实施时发现这个切法会造成**真实回归**:manager 在第 N 轮执行时刻落工具,advisor 要等第 N+1 轮请求才能看到那段旁白文本,于是文本的 `created_at` 晚于卡片,reload 按时间排序后**文本跑到卡片下面**——正是那段注释费劲要避免的问题。
- 而 `executeToolCalls` 的入参 `chatResponse` 里那条 AssistantMessage **同时带着旁白文本和 tool_calls**,所以 manager 完全有能力按"先文本、后工具"的正确顺序一次落完。
- 因此 advisor 的全部职责(旁白文本落库、`getPersistedInterleavedText`、`getCurrentParentUuid`)都迁进 manager,`PersistingToolCallAdvisor` 整个删除,`ChatClient` 不再注册它。结果是**只剩一个落库入口**,顺序天然正确。

### Decision 4a:`knownToolCallIds` 机制随之删除

- 旧架构需要它,是因为 advisor 观察的 instructions 里混着跨轮读回的历史工具调用,得靠 id 集合排除。
- 新架构不需要:`chatResponse` 里只有**本轮**模型刚请求的 tool_calls,历史的压根不在里面;`conversationHistory` 里的历史工具响应则按本轮 toolCallId 过滤掉。去重是结构性成立的,不再需要调用方传一个集合进来。
- `SseReplyService` 里那段计算 `knownToolCallIds` 的代码一并删除。

### Decision 5:`parentUuid` 链尾串接不再有并发问题

- 旧设计里链尾游标(`tailParentUuids`)靠 advisor 串行观察天然有序。搬到执行层后本来担心"同一轮多个工具并发执行会让链式 parentUuid 竞态"。
- 这个担心在 `ToolCallingManager` 这个挂载点上**自然消解**:`executeToolCalls` 是"整轮一次调用、整轮一次返回"的粒度,一次拿到这一轮所有 tool_calls 与所有响应,按 list 顺序串 parentUuid 即可,不存在并发写同一个游标的场景。
- (这也是选 manager 而非 `ToolCallback` 的附带好处:后者是每个工具一次调用,反而要自己处理顺序。)

### Decision 6:本次只迁移落库触发点,不启用 `returnDirect`

- 迁移完成、行为验证无回归之后,`returnDirect` 才具备可用前提。但**本次不改任何 `@Tool` 的 `returnDirect`**,也不改卡片工具的交互行为(不加 `introText` 参数、不动"生成卡片后模型还会说话"这件事)。
- 理由:这次要证明的是"解耦本身是对的",把它和一个会改变用户可见行为的功能开关混在一次改动里,回归时分不清是哪一半的责任。

## 本次不覆盖(明确排除)

- **启用 `returnDirect` / 让模型生成卡片后闭嘴**:本次的动机,但不是本次的目标。解耦落地后单独评估——那时还要回答一个独立问题:`returnDirect` 会把工具返回值当最终回答文本吐给用户,卡片 JSON 需要额外处理(比如返回空串 + 靠 `ActivitySnapshot` 单独推卡片)。
- **卡片上方旁白改成工具显式参数(`introText`)**:交互设计改动,与本次架构解耦无关。
- **其它工具集(记忆/资源/技能)的行为调整**:它们会自动走到新的落库路径上(因为只有一处 `executeToolCalls`),但本次不为它们做任何专门适配或行为变更。
- **Anthropic 路径的验证**:`AiChatModelFactory.createAnthropic` 也走同一个 `createChatClient`,理论上一并生效;但当前配置只用 OpenAI 兼容 provider(deepseek/dashscope),本次不专门验证 Anthropic 路径。

## 项目结构(受影响文件)

```
backend/.../ai/context/(新) PersistingToolCallingManager.java     → 装饰 ToolCallingManager,
                                                                    executeToolCalls 后落库 + 发事件
backend/.../ai/context/PersistingToolCallAdvisor.java             → 【删除】职责全部迁入 manager
backend/.../ai/model/AiChatModelFactory.java                      → createChatClient 改用 5 参
                                                                    ChatClient.builder(...),传入带
                                                                    自定义 manager 的 ToolCallingAdvisor.Builder
backend/.../ai/application/stream/SseReplyService.java            → toolContext 补落库上下文;
                                                                    删掉 knownToolCallIds 计算
backend/.../ai/application/AiAnalysePollingService.java            → 同样改走 toolContext(阻塞 .call() 路径)
backend/.../ai/context/PersistingToolCallAdvisorTest.java          → 【删除】断言迁入新测试
backend/.../(新) PersistingToolCallingManagerTest.java             → 新增:执行即落库(无续问场景)、
                                                                    卡片发 ActivitySnapshot、真实 id 落库
```

## Commands

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
cd backend

# 构建 + 全量测试
bash ./mvnw -B install

# 只跑相关测试
bash ./mvnw -q -pl pocketmind-server test \
  -Dtest=PersistingToolCallingManagerTest,PersistingToolCallAdvisorTest,A2uiChoiceCardToolSetTest \
  -Dsurefire.failIfNoSpecifiedTests=false

# 部署验证(完整步骤见 CLAUDE.md)
scp -P 36000 pocketmind-server/target/pocketmind-server-0.0.1-SNAPSHOT.jar \
  root@mimiczhang-any1.devcloud.woa.com:/data/pocketmind/app.jar
ssh -p 36000 root@mimiczhang-any1.devcloud.woa.com '/data/pocketmind/start-app.sh'
```

## Code Style

沿用现有约定:注释中文、说明"为什么"而非"做了什么"、不留 spec/task 编号痕迹。

```java
/**
 * 工具落库装饰器:在工具真正执行完成后落 TOOL_CALL/TOOL_RESULT 并推送客户端事件。
 *
 * <p>挂在 ToolCallingManager 而不是 advisor 链上,是因为"工具调用产生了结果"是执行完成
 * 那一刻就成立的事实,与框架接下来要不要把结果续问给模型无关。挂在 advisor 上会让落库
 * 依赖那次续问请求——returnDirect 之类跳过续问的正常控制流会让落库被静默跳过。
 *
 * <p>选这一层的另一个原因是拿得到真实 toolCallId:executeToolCalls 的入参 ChatResponse
 * 里带着模型分配的 tool_calls,返回值里带着配对的响应。OpenAI 兼容协议校验
 * tool_call_id 必须与 tool_calls[].id 对应,伪造的 id 会被网关拒,所以落库必须用真实值——
 * ToolCallback 那一层的签名里没有 id,不能用来落库。
 */
public class PersistingToolCallingManager implements ToolCallingManager {

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse chatResponse) {
        ToolExecutionResult result = delegate.executeToolCalls(prompt, chatResponse);
        // 落库 + 判卡片 + 发事件,用 chatResponse/result 里的真实 toolCallId
        return result;
    }
}
```

## Testing Strategy

- JUnit 5 + AssertJ,测试放 `backend/pocketmind-server/src/test/java/...`,与被测类同包。
- **新增关键断言(本次的核心证明)**:直接调一次 `executeToolCalls(...)`,**不发生任何后续请求**,断言 `TOOL_CALL`/`TOOL_RESULT` 已落库、`ActivitySnapshot` 已发出。这条断言在旧架构下必然失败(旧架构必须等下一轮请求),是解耦有没有真正做到的唯一判据。
- 补一条断言:落库的 `toolCallId` 等于 `chatResponse` 里模型给的真实 id(守住 Decision 2,防止以后有人改成自生成)。
- 现有 `PersistingToolCallAdvisorTest` 的 5 个用例不能回归:工具落库部分随逻辑迁移调整,旁白文本部分保留原处。
- 端到端手动验证:真机聊天触发一次选择卡片,确认卡片正常渲染、reload 后定格态正常、跨轮追问时模型仍能看到上一轮卡片内容(证明落库与历史重建都没坏)。

## Boundaries

- **Always**:迁移逻辑时照搬 `tryParseA2uiEnvelope`/`isA2uiMessage` 判定规则,不顺手"优化";落库一律用真实 toolCallId;改完先跑既有测试确认无回归再谈新功能。
- **Ask first**:要动 `AiChatService.toSpringAiMessages` 的历史重建逻辑(D12 既有决策);要顺带调整记忆/资源/技能工具集的行为;要改 `AiFailoverRouter` 的 `markToolExecutionStarted` 降级保护语义;要把 advisor param 那套上下文彻底删掉(Decision 3 决定两边并存)。
- **Never**:本次启用任何 `returnDirect`;落库时自生成/伪造 toolCallId;为了拿 id 去反射或魔改框架内部(官方注入点已经够用);把工具落库与旁白文本落库拆到两个不同时刻触发(顺序会错)。

## Success Criteria

1. 工具执行完成即落库 + 推送,不依赖任何后续模型请求——由"无续问场景"单测证明(旧架构下该测试必然失败)。
2. 落库的 `toolCallId` 是模型分配的真实值,由单测守住。
3. `PersistingToolCallAdvisor` 已删除,落库只有 manager 一个入口,旁白文本与工具的先后顺序由同一次调用保证。
4. 现有 A2UI 卡片端到端行为无回归:卡片正常渲染、reload 定格、跨轮历史可见。
5. `bash ./mvnw -B install` 全量测试通过。

## Open Questions(已全部解决)

1. ~~装饰时委托对象怎么建?~~ **已解决**:反编译 `DefaultChatClientBuilder` 5 参构造函数,框架自己就是 `ToolCallingManager.builder().observationRegistry(observationRegistry).build()` 内联建的,**不从容器注入**。照同样方式建委托对象即行为等价。
2. ~~`ToolCallingAdvisor.Builder` 的开关默认值会不会被改掉?~~ **已解决**:同一段字节码显示框架在那个 builder 上**只设 `.toolCallingManager(...)` 一项**,`conversationHistoryEnabled` 等全部留在 `Builder` 自己的字段默认值上。所以只设同一项即逐字节等价配置,不需要知道那些开关的值——两边都没碰。隐性回归风险归零。
