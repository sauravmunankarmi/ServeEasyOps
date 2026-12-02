import 'package:flutter/services.dart';

typedef CatalogueHeader = ({bool online, int pending});

abstract interface class CatalogueBridge {
  bool get embedded;
  Future<Uri> baseUrl();
  Future<String> sessionToken();
  Stream<CatalogueHeader> headers();
  Future<void> leave();
}

class StandaloneCatalogueBridge implements CatalogueBridge {
  const StandaloneCatalogueBridge({this.header});

  final CatalogueHeader? header;

  @override
  bool get embedded => false;

  @override
  Future<Uri> baseUrl() async => Uri.https('standalone.example.invalid');

  @override
  Future<String> sessionToken() async => 'standalone-fixture';

  @override
  Stream<CatalogueHeader> headers() =>
      header == null ? const Stream.empty() : Stream.value(header!);

  @override
  Future<void> leave() async {}
}

class AndroidCatalogueBridge implements CatalogueBridge {
  const AndroidCatalogueBridge();

  static const _methods = MethodChannel('serveeasy/catalogue/methods');
  static const _events = EventChannel('serveeasy/catalogue/header');

  Future<bool> canEditServices() async =>
      await _methods.invokeMethod<bool>('canEditServices') ?? false;

  Future<String> catalogueRequest(
    String method,
    Map<String, Object?> arguments,
  ) async {
    if (method == 'serviceSaved') {
      await _methods.invokeMethod<void>(method, arguments);
      return '';
    }
    final body = await _methods.invokeMethod<String>(method, arguments);
    if (body == null) throw const FormatException('Missing catalogue response');
    return body;
  }

  @override
  bool get embedded => true;

  @override
  Future<Uri> baseUrl() async {
    final value = await _request('baseUrl', 'missing_host');
    final url = Uri.tryParse(value);
    if (url == null || !url.hasAuthority || url.host.isEmpty) {
      throw PlatformException(code: 'missing_host');
    }
    return url;
  }

  @override
  Future<String> sessionToken() => _request('sessionToken', 'missing_session');

  Future<String> _request(String method, String errorCode) async {
    try {
      final value = await _methods.invokeMethod<String>(method);
      if (value == null || value.isEmpty) {
        throw PlatformException(code: errorCode);
      }
      return value;
    } on MissingPluginException {
      throw PlatformException(code: 'missing_host');
    }
  }

  @override
  Stream<CatalogueHeader> headers() =>
      _events.receiveBroadcastStream().map((data) {
        if (data
            case {'online': final bool online, 'pending': final int pending}
            when pending >= 0) {
          return (online: online, pending: pending);
        }
        throw PlatformException(code: 'invalid_header');
      });

  @override
  Future<void> leave() => SystemNavigator.pop();
}
