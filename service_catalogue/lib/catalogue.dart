import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'catalogue_repository.dart';

@immutable
class Service {
  const Service(
    this.id,
    this.name,
    this.description,
    this.minutes,
    this.priceInPaisa, {
    this.active = true,
  }) : assert(minutes > 0),
       assert(priceInPaisa >= 0);

  final String id;
  final String name;
  final String description;
  final int minutes;
  final int priceInPaisa;
  final bool active;

  String get duration => '$minutes min';
  String get price => 'NPR ${_formatPrice(priceInPaisa, group: true)}';
  String get editablePrice => _formatPrice(priceInPaisa);

  static String _formatPrice(int paisa, {bool group = false}) {
    final whole = (paisa ~/ 100).toString();
    final rupees = group
        ? whole.replaceAllMapped(RegExp(r'\B(?=(\d{3})+(?!\d))'), (_) => ',')
        : whole;
    final fraction = paisa % 100;
    return fraction == 0
        ? rupees
        : '$rupees.${fraction.toString().padLeft(2, '0')}';
  }

  static int? parsePrice(String input) {
    final match = RegExp(r'^(\d+)(?:\.(\d{1,2}))?$').firstMatch(input.trim());
    if (match == null) return null;
    final digits = '${match[1]}${(match[2] ?? '').padRight(2, '0')}';
    return int.tryParse(digits);
  }

  static int? parseMinutes(String input) {
    final value = input.trim();
    if (!RegExp(r'^\d+$').hasMatch(value)) return null;
    final minutes = int.tryParse(value);
    return minutes != null && minutes > 0 ? minutes : null;
  }
}

const pitchServices = [
  Service(
    'kitchen',
    'Kitchen deep clean',
    'Deep clean kitchen surfaces, appliances and floors.',
    60,
    240000,
  ),
  Service(
    'bathroom',
    'Bathroom refresh',
    'Clean bathroom fixtures, mirrors and tiles.',
    45,
    150000,
  ),
  Service(
    'home',
    'Home cleaning',
    'Dust, vacuum and mop the main living areas.',
    90,
    320000,
  ),
  Service(
    'sofa',
    'Sofa cleaning',
    'Vacuum upholstery and clean surface stains.',
    75,
    280000,
  ),
];

class Catalogue extends ChangeNotifier {
  Catalogue([Iterable<Service> initial = pitchServices])
    : _services = {for (final service in initial) service.id: service},
      repository = null,
      _onExpired = null;

  Catalogue.remote(this.repository, this._onExpired) : _services = {};

  final Map<String, Service> _services;
  final CatalogueRepository? repository;
  final Future<void> Function()? _onExpired;
  final _visibleIds = <String>{};
  final availabilityTargets = <String, bool>{};
  final availabilityErrors = <String>{};
  final _writes = <String, int>{};
  int _writeVersion = 0;
  bool _disposed = false;
  bool started = false;
  bool loading = false;
  bool appending = false;
  bool loadFailed = false;
  bool appendFailed = false;
  int? nextPage;
  int _generation = 0;
  String _query = '';
  int _nextId = 0;

  Iterable<Service> get services => _services.values;
  Service? find(String id) => _services[id];
  Iterable<Service> get visibleServices =>
      repository == null ? services : _visibleIds.map((id) => _services[id]!);

  Future<void> search(String input) async {
    if (repository == null || _disposed) return;
    _query = input.trim().toLowerCase();
    started = true;
    loading = true;
    appending = false;
    loadFailed = false;
    appendFailed = false;
    nextPage = null;
    _visibleIds.clear();
    final generation = ++_generation;
    notifyListeners();
    await _load(1, generation, first: true);
  }

  Future<void> append() async {
    final page = nextPage;
    if (_disposed || page == null || appending || loading) return;
    appending = true;
    appendFailed = false;
    notifyListeners();
    await _load(page, _generation, first: false);
  }

  Future<void> _load(int page, int generation, {required bool first}) async {
    bool current() => !_disposed && generation == _generation;
    final version = _writeVersion;
    try {
      final response = await repository!.page(page, _query);
      if (!current()) return;
      for (final service in response.items) {
        if ((_writes[service.id] ?? 0) <= version) {
          _services[service.id] = service;
          _visibleIds.add(service.id);
        } else if (_services[service.id]!.name.toLowerCase().contains(_query)) {
          _visibleIds.add(service.id);
        }
      }
      nextPage = response.nextPage;
    } catch (error) {
      await _handleSession(error);
      if (!current()) return;
      if (first) {
        loadFailed = true;
      } else {
        appendFailed = true;
      }
    } finally {
      if (current()) {
        loading = false;
        appending = false;
        notifyListeners();
      }
    }
  }

  Future<String> save({
    String? id,
    required String name,
    required String description,
    required int minutes,
    required int priceInPaisa,
  }) async {
    final remote = repository;
    if (remote != null) {
      try {
        final saved = await remote.save(
          id: id,
          name: name,
          description: description,
          minutes: minutes,
          priceInPaisa: priceInPaisa,
        );
        if (!_disposed) {
          _store(saved);
          if (saved.name.toLowerCase().contains(_query)) {
            _visibleIds.add(saved.id);
          } else {
            _visibleIds.remove(saved.id);
          }
          notifyListeners();
        }
        return saved.id;
      } catch (error) {
        await _handleSession(error);
        rethrow;
      }
    }
    final existing = id == null ? null : _services[id];
    if (id != null && existing == null) throw StateError('Service unavailable');
    if (id == null) {
      do {
        id = 'service-${++_nextId}';
      } while (_services.containsKey(id));
    }
    final serviceId = id;
    _services[serviceId] = Service(
      serviceId,
      name,
      description,
      minutes,
      priceInPaisa,
      active: existing?.active ?? true,
    );
    notifyListeners();
    return serviceId;
  }

  Future<void> setAvailability(String id, bool active) async {
    final service = _services[id];
    if (service == null ||
        service.active == active ||
        availabilityTargets.containsKey(id)) {
      return;
    }
    final remote = repository;
    if (remote != null) {
      availabilityErrors.remove(id);
      availabilityTargets[id] = active;
      notifyListeners();
      try {
        final saved = await remote.setActive(id, active);
        if (!_disposed) _store(saved);
      } catch (error) {
        await _handleSession(error);
        if (!_disposed) availabilityErrors.add(id);
      } finally {
        if (!_disposed) {
          availabilityTargets.remove(id);
          notifyListeners();
        }
      }
      return;
    }
    _services[id] = Service(
      id,
      service.name,
      service.description,
      service.minutes,
      service.priceInPaisa,
      active: active,
    );
    notifyListeners();
  }

  void _store(Service service) {
    _services[service.id] = service;
    _writes[service.id] = ++_writeVersion;
  }

  Future<void> _handleSession(Object error) async {
    if (!_disposed &&
        error is PlatformException &&
        error.code == 'missing_session') {
      await _onExpired?.call();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}
