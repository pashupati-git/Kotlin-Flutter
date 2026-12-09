import 'dart:async';

import 'package:flutter_catalogue/core/native_bridge.dart';
import 'package:flutter_catalogue/data/service_repository.dart';
import 'package:flutter_catalogue/main.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mocktail/mocktail.dart';

class MockServiceRepository extends Mock implements ServiceRepository {}

class MockNativeBridge extends Mock implements NativeBridge {}

void main() {
  late MockServiceRepository repository;
  late MockNativeBridge nativeBridge;
  late StreamController<LiveHeaderStatus> headerController;

  const services = [
    ServiceItem(
      id: 'SRV-01',
      name: 'Deep Home Cleaning',
      category: 'Cleaning',
      description: '3BHK sanitization',
      priceCents: 4500,
      durationMinutes: 120,
      isActive: true,
    ),
  ];

  setUp(() {
    repository = MockServiceRepository();
    nativeBridge = MockNativeBridge();
    headerController = StreamController<LiveHeaderStatus>.broadcast();

    when(
      () => nativeBridge.observeLiveHeader(),
    ).thenAnswer((_) => headerController.stream);
    when(
      () => repository.fetchServices(query: any(named: 'query')),
    ).thenAnswer((_) async => services);
    when(() => nativeBridge.reportError(any())).thenAnswer((_) async {});
  });

  tearDown(() async {
    await headerController.close();
  });

  testWidgets('renders native EventChannel header and service list', (
    tester,
  ) async {
    await tester.pumpWidget(
      ServeEasyCatalogueApp(nativeBridge: nativeBridge, repository: repository),
    );
    await tester.pumpAndSettle();

    expect(find.text('Deep Home Cleaning'), findsOneWidget);
    expect(find.text('Active'), findsOneWidget);

    headerController.add(
      const LiveHeaderStatus(isOnline: true, pendingCount: 4),
    );
    await tester.pumpAndSettle();

    expect(find.text('Pending Bookings Today: 4'), findsOneWidget);
    expect(find.text('Online'), findsOneWidget);
  });

  testWidgets('validates Create Service form before submitting', (
    tester,
  ) async {
    await tester.pumpWidget(
      ServeEasyCatalogueApp(nativeBridge: nativeBridge, repository: repository),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const Key('add_service_fab')));
    await tester.pumpAndSettle();

    expect(find.text('Create Service'), findsWidgets);

    // Submit empty name + price -> validation errors appear
    await tester.tap(find.byKey(const Key('save_service_button')));
    await tester.pump();

    expect(find.text('Enter at least 3 characters.'), findsOneWidget);
    expect(find.text('Positive price'), findsOneWidget);
  });
}
