import 'dart:convert';

import 'package:flutter/services.dart';

import 'catalogue.dart';

typedef ServicePage = ({List<Service> items, int? nextPage});

class CatalogueRepository {
  const CatalogueRepository(this.request);

  final Future<String> Function(String method, Map<String, Object?> arguments)
  request;

  Future<ServicePage> page(int page, String query) async {
    final value = await _call('listServices', {'page': page, 'q': query});
    final next = value['next_page'] as int?;
    if (next != null && next <= page) {
      throw const FormatException('Invalid next catalogue page');
    }
    return (
      items: (value['items'] as List)
          .map((row) => _service(row as Map))
          .toList(),
      nextPage: next,
    );
  }

  Future<Service> save({
    String? id,
    required String name,
    required String description,
    required int minutes,
    required int priceInPaisa,
  }) async {
    final saved = _service(
      await _call(id == null ? 'createService' : 'updateService', {
        'id': ?id,
        'body': jsonEncode({
          'name': name,
          'description': description,
          'minutes': minutes,
          'price_paisa': priceInPaisa,
        }),
      }),
    );
    if (id != null && saved.id != id) {
      throw const FormatException('The response changed the service ID');
    }
    try {
      await request('serviceSaved', {
        'id': saved.id,
        'operation': id == null ? 'create' : 'edit',
      });
    } on PlatformException {
      // The service is already saved. A host notification error must not retry POST.
    } on MissingPluginException {
      // The host may have closed since accepting the write.
    }
    return saved;
  }

  Future<Service> setActive(String id, bool active) async {
    final saved = _service(
      await _call('setServiceActive', {
        'id': id,
        'body': jsonEncode({'active': active}),
      }),
    );
    if (saved.id != id) throw const FormatException('Unexpected service ID');
    return saved;
  }

  Future<Map<String, dynamic>> _call(
    String method,
    Map<String, Object?> arguments,
  ) async =>
      jsonDecode(await request(method, arguments)) as Map<String, dynamic>;

  Service _service(Map data) {
    final id = data['id'] as String;
    final minutes = data['minutes'] as int;
    final price = data['price_paisa'] as int;
    if (id.isEmpty || minutes <= 0 || price < 0) {
      throw const FormatException('Invalid service response');
    }
    return Service(
      id,
      data['name'] as String,
      data['description'] as String,
      minutes,
      price,
      active: data['active'] as bool,
    );
  }
}
