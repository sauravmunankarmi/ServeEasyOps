import 'dart:async';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import 'catalogue.dart';
import 'catalogue_bridge.dart';
import 'catalogue_repository.dart';
import 'service_sheet.dart';
import 'status_notice.dart';

void main() => runApp(const MyApp());

@pragma('vm:entry-point')
void catalogueEmbeddedMain() =>
    runApp(const MyApp(bridge: AndroidCatalogueBridge()));

class MyApp extends StatelessWidget {
  const MyApp({super.key, this.bridge = const StandaloneCatalogueBridge()});

  final CatalogueBridge bridge;

  @override
  Widget build(BuildContext context) => ChangeNotifierProvider(
    create: (_) {
      final host = bridge;
      return host is AndroidCatalogueBridge
          ? Catalogue.remote(
              CatalogueRepository(host.catalogueRequest),
              host.leave,
            )
          : Catalogue();
    },
    child: CatalogueApp(bridge: bridge),
  );
}

class CatalogueApp extends StatelessWidget {
  const CatalogueApp({
    super.key,
    this.bridge = const StandaloneCatalogueBridge(),
  });

  final CatalogueBridge bridge;

  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'Service catalogue',
    theme: _theme(false),
    darkTheme: _theme(true),
    home: CataloguePage(bridge: bridge),
  );

  ThemeData _theme(bool dark) {
    final scheme =
        ColorScheme.fromSeed(
          seedColor: const Color(0xff174f40),
          brightness: dark ? Brightness.dark : Brightness.light,
        ).copyWith(
          primary: Color(dark ? 0xffbddebf : 0xff174f40),
          onPrimary: Color(dark ? 0xff153326 : 0xffffffff),
          surface: Color(dark ? 0xff172a24 : 0xffffffff),
          surfaceContainerHighest: Color(dark ? 0xff20372e : 0xffebeee6),
          onSurface: Color(dark ? 0xfff2f5eb : 0xff172b25),
          onSurfaceVariant: Color(dark ? 0xffaec1b4 : 0xff50645a),
          primaryContainer: Color(dark ? 0xff284c3c : 0xffd9e9db),
          onPrimaryContainer: Color(dark ? 0xffd4e9d8 : 0xff194233),
          outline: Color(dark ? 0xff83998b : 0xff728176),
          outlineVariant: Color(dark ? 0xff3c5247 : 0xffccd5ca),
          error: Color(dark ? 0xffffb8b1 : 0xff973a3f),
          errorContainer: Color(dark ? 0xff482b2c : 0xfff9e4e1),
        );
    final canvas = Color(dark ? 0xff101e1a : 0xfff6f6f0);
    return ThemeData(
      useMaterial3: true,
      colorScheme: scheme,
      scaffoldBackgroundColor: canvas,
      appBarTheme: AppBarTheme(backgroundColor: canvas),
      inputDecorationTheme: const InputDecorationTheme(
        border: OutlineInputBorder(),
      ),
    );
  }
}

class CataloguePage extends StatefulWidget {
  const CataloguePage({super.key, required this.bridge});

  final CatalogueBridge bridge;

  @override
  State<CataloguePage> createState() => _CataloguePageState();
}

class _CataloguePageState extends State<CataloguePage>
    with WidgetsBindingObserver {
  final _search = TextEditingController();
  final _newService = FocusNode();
  StreamSubscription<CatalogueHeader>? _headerSubscription;
  Future<void> _previousCancellation = Future.value();
  CatalogueHeader? _header;
  String? _hostError;
  bool _ready = false;
  bool _canEdit = false;
  bool _listening = false;
  int _attachment = 0;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    if (!widget.bridge.embedded ||
        WidgetsBinding.instance.lifecycleState == AppLifecycleState.resumed) {
      unawaited(_connect());
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      unawaited(_connect());
    } else if (state == AppLifecycleState.hidden ||
        state == AppLifecycleState.paused ||
        state == AppLifecycleState.detached) {
      _disconnect();
    }
  }

  Future<void> _connect() async {
    if (_listening) return;
    _listening = true;
    final attachment = ++_attachment;
    final bridge = widget.bridge;
    bool current() => mounted && attachment == _attachment;
    try {
      await _previousCancellation;
      if (!current()) return;
      if (bridge.embedded) {
        await bridge.baseUrl();
        if (!current()) return;
        await bridge.sessionToken();
        final canEdit =
            bridge is AndroidCatalogueBridge && await bridge.canEditServices();
        if (!mounted || attachment != _attachment) return;
        setState(() {
          _hostError = null;
          _ready = true;
          _canEdit = canEdit;
        });
        final catalogue = context.read<Catalogue>();
        if (!catalogue.started) unawaited(catalogue.search(_search.text));
      }
      _headerSubscription = bridge.headers().listen(
        (header) {
          if (current()) setState(() => _header = header);
        },
        onError: (Object error) {
          if (!current()) return;
          _disconnect();
          setState(() => _hostError = 'missing_host');
        },
      );
    } on PlatformException catch (error) {
      if (!current()) return;
      _disconnect();
      setState(() => _hostError = error.code);
      if (error.code == 'missing_session') await bridge.leave();
    }
  }

  void _disconnect() {
    _attachment++;
    _listening = false;
    final cancellation = _headerSubscription?.cancel();
    if (cancellation != null) _previousCancellation = cancellation;
    _headerSubscription = null;
  }

  void _applySearch() {
    setState(() {});
    unawaited(context.read<Catalogue>().search(_search.text));
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _disconnect();
    _search.dispose();
    _newService.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final catalogue = context.watch<Catalogue>();
    final canEdit = !widget.bridge.embedded || _canEdit;
    final query = _search.text.trim().toLowerCase();
    final services =
        (catalogue.repository != null
                ? catalogue.visibleServices
                : catalogue.services.where(
                    (service) => service.name.toLowerCase().contains(query),
                  ))
            .toList();

    return Scaffold(
      appBar: AppBar(
        title: const Text('Service catalogue'),
        leading: widget.bridge.embedded
            ? BackButton(onPressed: widget.bridge.leave)
            : null,
      ),
      body: widget.bridge.embedded && (_hostError != null || !_ready)
          ? Center(
              child: _hostError == null
                  ? const CircularProgressIndicator()
                  : SingleChildScrollView(
                      padding: const EdgeInsets.all(20),
                      child: StatusNotice(
                        _hostError == 'missing_session'
                            ? 'Sign in to open the catalogue'
                            : 'Catalogue host unavailable',
                        action: FilledButton(
                          onPressed: _hostError == 'missing_session'
                              ? widget.bridge.leave
                              : _connect,
                          child: Text(
                            _hostError == 'missing_session'
                                ? 'Back'
                                : 'Try again',
                          ),
                        ),
                      ),
                    ),
            )
          : SafeArea(
              bottom: false,
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: Column(
                  children: [
                    if (_header case (:final online, :final pending))
                      Padding(
                        padding: const EdgeInsets.only(bottom: 12),
                        child: StatusNotice(
                          '${online ? 'Online' : 'Offline'} · $pending pending ${pending == 1 ? 'booking' : 'bookings'}',
                          kind: online ? NoticeKind.online : NoticeKind.offline,
                        ),
                      ),
                    TextField(
                      controller: _search,
                      onChanged: (_) => _applySearch(),
                      decoration: const InputDecoration(
                        labelText: 'Search services',
                        prefixIcon: Icon(Icons.search),
                      ),
                    ),
                    if (catalogue.loading)
                      const Expanded(
                        child: Center(child: CircularProgressIndicator()),
                      )
                    else if (catalogue.loadFailed)
                      Expanded(
                        child: Center(
                          child: SingleChildScrollView(
                            padding: const EdgeInsets.symmetric(vertical: 8),
                            child: StatusNotice(
                              "Couldn't load services",
                              action: FilledButton(
                                onPressed: _applySearch,
                                child: const Text('Retry'),
                              ),
                            ),
                          ),
                        ),
                      )
                    else if (services.isEmpty)
                      Expanded(
                        child: Center(
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Text(
                                query.isEmpty
                                    ? 'No services yet'
                                    : 'No services match your search',
                              ),
                              if (query.isNotEmpty)
                                TextButton(
                                  onPressed: () {
                                    _search.clear();
                                    _applySearch();
                                  },
                                  child: const Text('Clear search'),
                                ),
                            ],
                          ),
                        ),
                      )
                    else
                      Expanded(
                        child: NotificationListener<ScrollEndNotification>(
                          onNotification: (notification) {
                            if (notification.metrics.extentAfter < 80 &&
                                !catalogue.appendFailed &&
                                catalogue.nextPage != null) {
                              WidgetsBinding.instance.addPostFrameCallback((_) {
                                if (mounted && !catalogue.appendFailed) {
                                  unawaited(catalogue.append());
                                }
                              });
                            }
                            return false;
                          },
                          child: ListView.separated(
                            padding: const EdgeInsets.symmetric(vertical: 8),
                            itemCount:
                                services.length +
                                (catalogue.nextPage == null ? 0 : 1),
                            separatorBuilder: (_, _) =>
                                const Divider(height: 1),
                            itemBuilder: (_, index) {
                              if (index < services.length) {
                                return ServiceRow(
                                  canEdit: canEdit,
                                  key: ValueKey(services[index].id),
                                  service: services[index],
                                );
                              }
                              if (catalogue.appending) {
                                return const Center(
                                  child: CircularProgressIndicator(),
                                );
                              }
                              if (catalogue.appendFailed) {
                                return Padding(
                                  padding: const EdgeInsets.only(top: 8),
                                  child: StatusNotice(
                                    "Couldn't load more services",
                                    action: FilledButton(
                                      onPressed: catalogue.append,
                                      child: const Text('Retry'),
                                    ),
                                  ),
                                );
                              }
                              return TextButton(
                                onPressed: catalogue.append,
                                child: const Text('Load more'),
                              );
                            },
                          ),
                        ),
                      ),
                  ],
                ),
              ),
            ),
      bottomNavigationBar:
          widget.bridge.embedded && (!_ready || _hostError != null)
          ? null
          : !canEdit
          ? const SafeArea(
              minimum: EdgeInsets.fromLTRB(20, 8, 20, 12),
              child: Text('View only. Only admins can change services.'),
            )
          : SafeArea(
              minimum: const EdgeInsets.fromLTRB(20, 8, 20, 12),
              child: FilledButton.icon(
                focusNode: _newService,
                onPressed: () async {
                  await openServiceSheet(context);
                  if (mounted) _newService.requestFocus();
                },
                icon: const Icon(Icons.add),
                label: const Text('New service'),
              ),
            ),
    );
  }
}

class ServiceRow extends StatefulWidget {
  const ServiceRow({super.key, required this.service, this.canEdit = true});

  final Service service;
  final bool canEdit;

  @override
  State<ServiceRow> createState() => _ServiceRowState();
}

class _ServiceRowState extends State<ServiceRow> {
  final _focus = FocusNode();

  @override
  void dispose() {
    _focus.dispose();
    super.dispose();
  }

  Future<void> _open() async {
    await openServiceSheet(
      context,
      id: widget.service.id,
      canEdit: widget.canEdit,
    );
    if (mounted) _focus.requestFocus();
  }

  @override
  Widget build(BuildContext context) {
    final service = widget.service;
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final icon = switch (service.id) {
      'kitchen' => Icons.kitchen_outlined,
      'bathroom' => Icons.bathtub_outlined,
      'home' => Icons.home_outlined,
      'sofa' => Icons.weekend_outlined,
      _ => Icons.cleaning_services_outlined,
    };
    return Semantics(
      button: true,
      label:
          '${service.name}, ${service.minutes} minutes, '
          '${service.price.substring(4)} Nepalese rupees',
      onTapHint: 'open service',
      onTap: _open,
      child: InkWell(
        excludeFromSemantics: true,
        focusNode: _focus,
        onTap: _open,
        child: ExcludeSemantics(
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 72),
            child: Padding(
              padding: const EdgeInsets.symmetric(vertical: 10),
              child: LayoutBuilder(
                builder: (context, constraints) {
                  final stackPrice =
                      constraints.maxWidth < 300 ||
                      MediaQuery.textScalerOf(context).scale(16) >= 25;
                  final price = Text(
                    service.price,
                    style: theme.textTheme.titleMedium,
                    textAlign: stackPrice ? TextAlign.start : TextAlign.end,
                  );
                  return Row(
                    children: [
                      Container(
                        width: 40,
                        height: 40,
                        decoration: BoxDecoration(
                          color: colors.primaryContainer,
                          borderRadius: BorderRadius.circular(10),
                        ),
                        child: Icon(icon, color: colors.onPrimaryContainer),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              service.name,
                              style: theme.textTheme.titleMedium,
                            ),
                            Text(
                              service.duration,
                              style: TextStyle(color: colors.onSurfaceVariant),
                            ),
                            if (stackPrice) price,
                          ],
                        ),
                      ),
                      if (!stackPrice) ...[
                        const SizedBox(width: 12),
                        ConstrainedBox(
                          constraints: BoxConstraints(
                            maxWidth: constraints.maxWidth * 0.42,
                          ),
                          child: price,
                        ),
                      ],
                    ],
                  );
                },
              ),
            ),
          ),
        ),
      ),
    );
  }
}
