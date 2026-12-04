import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';
import 'package:service_catalogue/catalogue.dart';
import 'package:service_catalogue/catalogue_bridge.dart';
import 'package:service_catalogue/main.dart';

Future<Catalogue> openCatalogue(WidgetTester tester) async {
  final catalogue = Catalogue();
  addTearDown(catalogue.dispose);
  await tester.pumpWidget(
    ChangeNotifierProvider.value(value: catalogue, child: const CatalogueApp()),
  );
  return catalogue;
}

Future<void> press(WidgetTester tester, Finder finder) async {
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> enter(WidgetTester tester, int field, String value) async {
  final finder = find.byType(TextFormField).at(field);
  await tester.ensureVisible(finder);
  await tester.enterText(finder, value);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('staff can read the service but cannot edit it', (tester) async {
    final catalogue = Catalogue();
    addTearDown(catalogue.dispose);
    await tester.pumpWidget(
      ChangeNotifierProvider.value(
        value: catalogue,
        child: MaterialApp(
          home: Scaffold(
            body: ServiceRow(service: pitchServices.first, canEdit: false),
          ),
        ),
      ),
    );
    await press(tester, find.text('Kitchen deep clean'));
    await press(tester, find.text('Edit service'));
    expect(find.text('Only admins can edit services.'), findsOneWidget);
    expect(find.byType(TextFormField), findsNothing);
    expect(
      tester.widget<SwitchListTile>(find.byType(SwitchListTile)).onChanged,
      isNull,
    );
    expect(catalogue.find('kitchen')?.price, 'NPR 2,400');
  });

  testWidgets(
    'fake host sends header changes and disposal cancels its listener',
    (tester) async {
      var cancellations = 0;
      final headers = StreamController<CatalogueHeader>(
        onCancel: () {
          cancellations++;
        },
      );
      addTearDown(headers.close);
      await tester.pumpWidget(MyApp(bridge: _FakeHost(headers.stream)));
      await tester.pumpAndSettle();
      headers.add((online: true, pending: 2));
      await tester.pumpAndSettle();
      expect(find.text('Online · 2 pending bookings'), findsOneWidget);
      headers.add((online: false, pending: 1));
      await tester.pumpAndSettle();
      expect(find.text('Offline · 1 pending booking'), findsOneWidget);
      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pumpAndSettle();
      expect(cancellations, 1);
    },
  );
  test('pitch price formats exactly and fractional NPR round trips', () {
    expect(pitchServices.first.duration, '60 min');
    expect(pitchServices.first.price, 'NPR 2,400');
    const service = Service('s', 'Name', 'Details', 45, 120001);
    expect(service.price, 'NPR 1,200.01');
    expect(Service.parsePrice(service.editablePrice), service.priceInPaisa);
    for (final value in ['', '-1', 'NaN', '1.001', '1e2']) {
      expect(Service.parsePrice(value), isNull);
    }
    for (final value in ['', '0', '-1', '1.5', 'abc']) {
      expect(Service.parseMinutes(value), isNull);
    }
    expect(Service.parsePrice('0'), 0);
    expect(Service.parseMinutes('45'), 45);
  });

  testWidgets(
    'search filters by name and Clear search restores all four in order',
    (tester) async {
      await openCatalogue(tester);
      expect(find.text('Service catalogue'), findsOneWidget);
      await tester.enterText(find.byType(TextField), 'KiT');
      await tester.pumpAndSettle();
      expect(find.text('Kitchen deep clean'), findsOneWidget);
      expect(find.text('Bathroom refresh'), findsNothing);
      await tester.enterText(find.byType(TextField), 'unmatched');
      await tester.pumpAndSettle();
      expect(find.text('No services match your search'), findsOneWidget);
      await press(tester, find.text('Clear search'));
      expect(
        tester
            .widgetList<ServiceRow>(find.byType(ServiceRow))
            .map((row) => row.service.id),
        ['kitchen', 'bathroom', 'home', 'sofa'],
      );
    },
  );

  testWidgets(
    'invalid edit preserves service and valid edit saves the same ID and availability',
    (tester) async {
      final catalogue = await openCatalogue(tester);
      await press(tester, find.text('Kitchen deep clean'));
      await press(tester, find.byType(SwitchListTile));
      expect(find.text('Inactive'), findsOneWidget);
      final original = catalogue.find('kitchen');
      await press(tester, find.text('Edit service'));
      await enter(tester, 0, '   ');
      await enter(tester, 1, '0');
      await enter(tester, 2, '-5');
      await enter(tester, 3, '');
      await press(tester, find.text('Save service'));
      expect(find.text('Enter a service name'), findsOneWidget);
      expect(find.text('Enter a duration greater than zero'), findsOneWidget);
      expect(find.text('Enter a price of zero or more'), findsOneWidget);
      expect(find.text('Add a description'), findsOneWidget);
      expect(
        tester
            .widget<TextField>(
              find
                  .descendant(
                    of: find.byType(Form),
                    matching: find.byType(TextField),
                  )
                  .first,
            )
            .focusNode!
            .hasFocus,
        isTrue,
      );
      expect(catalogue.find('kitchen'), same(original));
      await enter(tester, 0, ' Kitchen deep clean ');
      await enter(tester, 1, '60');
      await enter(tester, 2, '2600');
      await enter(tester, 3, ' Kitchen surfaces and floors. ');
      await press(tester, find.text('Save service'));
      expect(find.text('Service saved'), findsOneWidget);
      expect(catalogue.find('kitchen')!.priceInPaisa, 260000);
      expect(
        catalogue.find('kitchen')!.description,
        'Kitchen surfaces and floors.',
      );
      expect(catalogue.find('kitchen')!.active, isFalse);
      expect(catalogue.find('bathroom')!.active, isTrue);
      expect(catalogue.services.length, 4);

      await press(tester, find.text('Edit service'));
      await enter(tester, 2, '999');
      await press(tester, find.text('Cancel'));
      await press(tester, find.text('Keep editing'));
      expect(find.text('999'), findsOneWidget);
      await press(tester, find.text('Cancel'));
      await press(tester, find.text('Discard'));
      expect(catalogue.find('kitchen')!.price, 'NPR 2,600');
      await press(tester, find.byTooltip('Close'));
      expect(find.text('NPR 2,600'), findsOneWidget);
    },
  );

  testWidgets(
    'create saves Balcony wash once and returns to readable details',
    (tester) async {
      final catalogue = await openCatalogue(tester);
      await press(tester, find.text('New service'));
      await enter(tester, 0, 'Balcony wash');
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.text('Discard changes?'), findsOneWidget);
      await press(tester, find.text('Keep editing'));
      await enter(tester, 1, '45');
      await enter(tester, 2, '1200');
      await enter(tester, 3, 'Wash balcony tiles and clear the floor drain.');
      final save = find.text('Save service');
      await tester.ensureVisible(save);
      await tester.tap(save);
      await tester.tap(save);
      await tester.pumpAndSettle();
      expect(find.text('Service saved'), findsOneWidget);
      final saved = catalogue.services.singleWhere(
        (service) => service.name == 'Balcony wash',
      );
      expect(saved.id, isNot('kitchen'));
      expect(saved.active, isTrue);
      expect(saved.duration, '45 min');
      expect(saved.price, 'NPR 1,200');
      expect(catalogue.services.length, 5);
      await press(tester, find.byTooltip('Close'));
      await tester.enterText(find.byType(TextField), 'balcony');
      await tester.pumpAndSettle();
      expect(find.text('Balcony wash'), findsOneWidget);
    },
  );
}

class _FakeHost extends StandaloneCatalogueBridge {
  const _FakeHost(this.updates);

  final Stream<CatalogueHeader> updates;

  @override
  Stream<CatalogueHeader> headers() => updates;
}
