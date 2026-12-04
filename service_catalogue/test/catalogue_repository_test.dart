import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:service_catalogue/catalogue.dart';
import 'package:service_catalogue/catalogue_bridge.dart';
import 'package:service_catalogue/catalogue_repository.dart';

Map<String, Object> row(String id) => {
  'id': id,
  'name': id,
  'description': 'Service',
  'minutes': 45,
  'price_paisa': 120000,
  'active': true,
};

String page(List<String> ids, {int? next}) =>
    jsonEncode({'items': ids.map(row).toList(), 'next_page': next});

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('a failed page-one request can retry the same query', () async {
    final queries = <String>[];
    final model = Catalogue.remote(
      CatalogueRepository((method, args) async {
        expect(method, 'listServices');
        expect(args['page'], 1);
        queries.add(args['q'] as String);
        if (queries.length == 1) throw PlatformException(code: '500');
        return page(['kitchen']);
      }),
      () async {},
    );
    addTearDown(model.dispose);
    await model.search('');
    expect(model.loadFailed, isTrue);
    expect(model.visibleServices, isEmpty);
    await model.search('');
    expect(model.loadFailed, isFalse);
    expect(model.visibleServices.single.id, 'kitchen');
    expect(queries, ['', '']);
  });

  test('late search result is ignored and failed append retries without duplicates', () async {
    final delayed = Completer<String>();
    var appendAttempts = 0;
    final model = Catalogue.remote(
      CatalogueRepository((method, args) async {
        if (args['q'] == 'so') return delayed.future;
        expect(args['q'], 'kitchen');
        if (args['page'] == 1) return page(['kitchen'], next: 2);
        if (++appendAttempts == 1) throw PlatformException(code: '500');
        return page(['kitchen', 'kitchen-plus']);
      }),
      () async {},
    );
    addTearDown(model.dispose);
    final older = model.search(' SO ');
    await model.search(' Kitchen ');
    delayed.complete(page(['sofa']));
    await older;
    expect(model.visibleServices.map((s) => s.id), ['kitchen']);
    await model.append();
    expect(model.appendFailed, isTrue);
    expect(model.visibleServices.map((s) => s.id), ['kitchen']);
    await Future.wait([model.append(), model.append()]);
    expect(model.visibleServices.map((s) => s.id), ['kitchen', 'kitchen-plus']);
    await model.append();
    expect(appendAttempts, 2);
  });

  test('channel reports one successful save and no failed save or availability callback', () async {
    const channel = MethodChannel('serveeasy/catalogue/methods');
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    final saves = <({String id, String operation})>[];
    var reject = true;
    messenger.setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'createService':
          return jsonEncode(row('new-service'));
        case 'updateService':
          expect(call.arguments['id'], 'kitchen');
          if (reject) throw PlatformException(code: 'catalogue_request_failed');
          return jsonEncode(row('kitchen'));
        case 'setServiceActive':
          return jsonEncode({...row('kitchen'), 'active': false});
        case 'serviceSaved':
          saves.add((
            id: call.arguments['id'] as String,
            operation: call.arguments['operation'] as String,
          ));
          return null;
        default:
          throw StateError('Unexpected call ${call.method}');
      }
    });
    addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
    final repository = CatalogueRepository(
      const AndroidCatalogueBridge().catalogueRequest,
    );
    Future<Service> edit() => repository.save(
      id: 'kitchen',
      name: 'kitchen',
      description: 'Service',
      minutes: 45,
      priceInPaisa: 120000,
    );

    await expectLater(edit(), throwsA(isA<PlatformException>()));
    expect(saves, isEmpty);
    reject = false;
    expect((await edit()).id, 'kitchen');
    await repository.save(
      name: 'New service',
      description: 'Service',
      minutes: 30,
      priceInPaisa: 100000,
    );
    await repository.setActive('kitchen', false);
    expect(saves, [
      (id: 'kitchen', operation: 'edit'),
      (id: 'new-service', operation: 'create'),
    ]);
  });
}
