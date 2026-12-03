import 'package:material_ui/material_ui.dart';

enum NoticeKind { error, offline, online }

class StatusNotice extends StatelessWidget {
  const StatusNotice(
    this.message, {
    super.key,
    this.kind = NoticeKind.error,
    this.action,
  });

  final String message;
  final NoticeKind kind;
  final Widget? action;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final dark = theme.brightness == Brightness.dark;
    final (fill, ink, icon) = switch (kind) {
      NoticeKind.error => (
        colors.errorContainer,
        colors.error,
        Icons.priority_high,
      ),
      NoticeKind.offline => (
        Color(dark ? 0xff45391f : 0xfff8eacb),
        Color(dark ? 0xfff4d58e : 0xff73500f),
        Icons.wifi_off,
      ),
      NoticeKind.online => (
        colors.primaryContainer,
        colors.onPrimaryContainer,
        Icons.wifi,
      ),
    };
    return Semantics(
      container: true,
      liveRegion: true,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: fill,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: ink.withValues(alpha: 0.6)),
        ),
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              CircleAvatar(
                radius: 14,
                backgroundColor: ink,
                foregroundColor: fill,
                child: Icon(icon, size: 18),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 3),
                      child: Text(
                        message,
                        style: theme.textTheme.bodyLarge?.copyWith(
                          color: ink,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                    ),
                    if (action != null)
                      FilledButtonTheme(
                        data: FilledButtonThemeData(
                          style: FilledButton.styleFrom(
                            backgroundColor: ink,
                            foregroundColor: fill,
                          ),
                        ),
                        child: action!,
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
