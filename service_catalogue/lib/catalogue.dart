import 'package:flutter/foundation.dart';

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
    : _services = {for (final service in initial) service.id: service};

  final Map<String, Service> _services;
  int _nextId = 0;

  Iterable<Service> get services => _services.values;
  Service? find(String id) => _services[id];

  String save({
    String? id,
    required String name,
    required String description,
    required int minutes,
    required int priceInPaisa,
  }) {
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

  void setAvailability(String id, bool active) {
    final service = _services[id];
    if (service == null || service.active == active) return;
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
}
