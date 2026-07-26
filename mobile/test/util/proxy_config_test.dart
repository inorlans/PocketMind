import 'package:flutter_test/flutter_test.dart';
import 'package:pocketmind/util/proxy_config.dart';

void main() {
  group('GlobalHttpOverrides.isLocalAddress (局域网直连判断)', () {
    test('局域网/本机 IP → true', () {
      expect(GlobalHttpOverrides.isLocalAddress('127.0.0.1'), true);
      expect(GlobalHttpOverrides.isLocalAddress('localhost'), true);
      expect(GlobalHttpOverrides.isLocalAddress('192.168.1.4'), true);
      expect(GlobalHttpOverrides.isLocalAddress('10.0.0.5'), true);
      expect(GlobalHttpOverrides.isLocalAddress('172.20.1.1'), true);
    });

    test('公网 IP → false', () {
      expect(GlobalHttpOverrides.isLocalAddress('8.8.8.8'), false);
      expect(GlobalHttpOverrides.isLocalAddress('172.32.0.1'), false);
    });

    test('域名恰好有 4 个 "." 分段时不应误判为局域网地址', () {
      expect(
        GlobalHttpOverrides.isLocalAddress(
          'mimiczhang-any1.devcloud.woa.com',
        ),
        false,
      );
      expect(GlobalHttpOverrides.isLocalAddress('example.com'), false);
    });

    test('后两段非数字的畸形host不应仅凭前两段判定为局域网', () {
      expect(GlobalHttpOverrides.isLocalAddress('192.168.1.abc'), false);
    });
  });
}
