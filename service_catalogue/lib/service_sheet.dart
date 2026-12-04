import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import 'catalogue.dart';
import 'status_notice.dart';

Future<void> openServiceSheet(
  BuildContext context, {
  String? id,
  bool canEdit = true,
}) {
  if (id == null && !canEdit) return Future.value();
  FocusManager.instance.primaryFocus?.unfocus();
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    isDismissible: false,
    enableDrag: false,
    useSafeArea: true,
    builder: (_) => FractionallySizedBox(
      heightFactor: 0.9,
      child: _ServiceSheet(id: id, canEdit: canEdit),
    ),
  );
}

class _ServiceSheet extends StatefulWidget {
  const _ServiceSheet({this.id, required this.canEdit});
  final bool canEdit;
  final String? id;

  @override
  State<_ServiceSheet> createState() => _ServiceSheetState();
}

class _ServiceSheetState extends State<_ServiceSheet> {
  late String? _id = widget.id;
  late bool _editing = _id == null;
  bool _saved = false;
  bool _editDenied = false;

  @override
  Widget build(BuildContext context) {
    final catalogue = context.watch<Catalogue>();
    final service = _id == null ? null : catalogue.find(_id!);
    void close() => Navigator.of(context).pop();

    return Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
      child: SafeArea(
        top: false,
        child: SingleChildScrollView(
          key: ValueKey(_editing),
          padding: const EdgeInsets.fromLTRB(20, 16, 20, 24),
          child: _id != null && service == null
              ? StatusNotice(
                  'Service unavailable',
                  action: FilledButton(
                    onPressed: close,
                    child: const Text('Back to catalogue'),
                  ),
                )
              : _editing && widget.canEdit
              ? _ServiceForm(
                  service: service,
                  onCancel: () {
                    if (_id == null) {
                      close();
                    } else {
                      setState(() => _editing = false);
                    }
                  },
                  onSaved: (id) => setState(() {
                    _id = id;
                    _editing = false;
                    _saved = true;
                  }),
                )
              : Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Align(
                      alignment: Alignment.centerRight,
                      child: IconButton(
                        tooltip: 'Close',
                        onPressed: close,
                        icon: const Icon(Icons.close),
                      ),
                    ),
                    Text(
                      service!.name,
                      style: Theme.of(context).textTheme.headlineMedium,
                    ),
                    const SizedBox(height: 12),
                    Text(service.description),
                    const SizedBox(height: 16),
                    _ServiceFacts(service: service),
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Available for booking'),
                      subtitle: Text(service.active ? 'Active' : 'Inactive'),
                      value:
                          catalogue.availabilityTargets[service.id] ??
                          service.active,
                      onChanged:
                          !widget.canEdit ||
                              catalogue.availabilityTargets.containsKey(
                                service.id,
                              )
                          ? null
                          : (active) =>
                                catalogue.setAvailability(service.id, active),
                    ),
                    if (catalogue.availabilityErrors.contains(service.id))
                      const StatusNotice(
                        "Couldn't update availability. Try again.",
                      ),
                    if (_saved)
                      Semantics(
                        liveRegion: true,
                        child: const Text('Service saved'),
                      ),
                    if (_editDenied)
                      const StatusNotice('Only admins can edit services.'),
                    OutlinedButton(
                      onPressed:
                          catalogue.availabilityTargets.containsKey(service.id)
                          ? null
                          : () {
                              if (!widget.canEdit) {
                                setState(() => _editDenied = true);
                                return;
                              }
                              setState(() {
                                _editing = true;
                                _saved = false;
                              });
                            },
                      child: const Text('Edit service'),
                    ),
                  ],
                ),
        ),
      ),
    );
  }
}

class _ServiceFacts extends StatelessWidget {
  const _ServiceFacts({required this.service});
  final Service service;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    Widget fact(String label, Widget value) => Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label, style: theme.textTheme.labelMedium),
        value,
      ],
    );

    return DecoratedBox(
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final duration = fact(
              'Duration',
              Text(service.duration, style: theme.textTheme.titleLarge),
            );
            final price = fact(
              'Price',
              Text.rich(
                TextSpan(
                  text: 'NPR ',
                  style: theme.textTheme.labelMedium,
                  children: [
                    TextSpan(
                      text: service.price.substring(4),
                      style: theme.textTheme.titleLarge,
                    ),
                  ],
                ),
              ),
            );
            if (constraints.maxWidth < 260 ||
                MediaQuery.textScalerOf(context).scale(16) >= 25) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [duration, const SizedBox(height: 12), price],
              );
            }
            return Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(child: duration),
                Expanded(child: price),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _ServiceForm extends StatefulWidget {
  const _ServiceForm({
    this.service,
    required this.onCancel,
    required this.onSaved,
  });
  final Service? service;
  final VoidCallback onCancel;
  final ValueChanged<String> onSaved;

  @override
  State<_ServiceForm> createState() => _ServiceFormState();
}

class _ServiceFormState extends State<_ServiceForm> {
  final _form = GlobalKey<FormState>();
  late final _initial = [
    widget.service?.name ?? '',
    widget.service?.minutes.toString() ?? '',
    widget.service?.editablePrice ?? '',
    widget.service?.description ?? '',
  ];
  late final _fields = _initial
      .map((value) => TextEditingController(text: value))
      .toList();
  final _focus = List.generate(4, (_) => FocusNode());
  bool _saving = false;
  bool _confirming = false;
  bool _failed = false;

  @override
  void dispose() {
    for (final field in _fields) {
      field.dispose();
    }
    for (final node in _focus) {
      node.dispose();
    }
    super.dispose();
  }

  String? _error(int index, String value) => switch (index) {
    0 when value.trim().isEmpty => 'Enter a service name',
    1 when Service.parseMinutes(value) == null =>
      'Enter a duration greater than zero',
    2 when Service.parsePrice(value) == null => 'Enter a price of zero or more',
    3 when value.trim().isEmpty => 'Add a description',
    _ => null,
  };

  Future<void> _cancel() async {
    if (_saving || _confirming) return;
    final dirty = List.generate(
      _fields.length,
      (i) => i,
    ).any((i) => _fields[i].text != _initial[i]);
    if (!dirty) {
      widget.onCancel();
      return;
    }
    _confirming = true;
    final discard = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Discard changes?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Keep editing'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Discard'),
          ),
        ],
      ),
    );
    if (!mounted) return;
    _confirming = false;
    if (discard == true) widget.onCancel();
  }

  Future<void> _save() async {
    if (_saving) return;
    if (!_form.currentState!.validate()) {
      final firstInvalid = List.generate(
        _fields.length,
        (i) => i,
      ).firstWhere((i) => _error(i, _fields[i].text) != null);
      _focus[firstInvalid].requestFocus();
      return;
    }
    setState(() {
      _saving = true;
      _failed = false;
    });
    FocusScope.of(context).unfocus();
    await WidgetsBinding.instance.endOfFrame;
    if (!mounted) return;
    try {
      final id = await context.read<Catalogue>().save(
        id: widget.service?.id,
        name: _fields[0].text.trim(),
        minutes: Service.parseMinutes(_fields[1].text)!,
        priceInPaisa: Service.parsePrice(_fields[2].text)!,
        description: _fields[3].text.trim(),
      );
      if (mounted) widget.onSaved(id);
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _failed = true;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    const labels = [
      'Service name',
      'Duration (minutes)',
      'Price (NPR)',
      'Description',
    ];
    return PopScope<void>(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _cancel();
      },
      child: Form(
        key: _form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              widget.service == null ? 'New service' : 'Edit service',
              style: Theme.of(context).textTheme.headlineSmall,
            ),
            const SizedBox(height: 16),
            for (var i = 0; i < labels.length; i++)
              Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: TextFormField(
                  controller: _fields[i],
                  focusNode: _focus[i],
                  enabled: !_saving,
                  minLines: i == 3 ? 3 : 1,
                  maxLines: i == 3 ? 3 : 1,
                  keyboardType: switch (i) {
                    1 => TextInputType.number,
                    2 => const TextInputType.numberWithOptions(decimal: true),
                    3 => TextInputType.multiline,
                    _ => TextInputType.text,
                  },
                  decoration: InputDecoration(
                    labelText: labels[i],
                    floatingLabelBehavior: FloatingLabelBehavior.always,
                  ),
                  validator: (value) => _error(i, value ?? ''),
                  errorBuilder: (context, message) {
                    final theme = Theme.of(context);
                    return Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Icon(
                          Icons.error_outline,
                          color: theme.colorScheme.error,
                          size: 16,
                        ),
                        const SizedBox(width: 6),
                        Expanded(
                          child: Text(
                            message,
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color: theme.colorScheme.error,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                      ],
                    );
                  },
                ),
              ),
            if (_failed) const StatusNotice("Couldn't save service"),
            FilledButton(
              onPressed: _saving ? null : _save,
              child: Text(
                _saving
                    ? 'Saving.'
                    : _failed
                    ? 'Try again'
                    : 'Save service',
              ),
            ),
            TextButton(
              onPressed: _saving ? null : _cancel,
              child: const Text('Cancel'),
            ),
          ],
        ),
      ),
    );
  }
}
