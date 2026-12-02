import 'dart:async';

import 'package:bloc_test/bloc_test.dart';
import 'package:flutter_catalogue/bloc/catalogue_bloc.dart';
import 'package:flutter_catalogue/core/native_bridge.dart';
import 'package:flutter_catalogue/data/service_repository.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mocktail/mocktail.dart';

class MockServiceRepository extends Mock implements ServiceRepository {}

class MockNativeBridge extends Mock implements NativeBridge {}

void main() {
  late MockServiceRepository repository;
  late MockNativeBridge nativeBridge;
  late StreamController<LiveHeaderStatus> headerController;

  const sampleServices = [
    ServiceItem(
      id: 'SRV-01',
      name: 'Deep Home Cleaning',
      category: 'Cleaning',
      description: 'Full home cleaning',
      priceCents: 4500,
      durationMinutes: 120,
      isActive: true,
    ),
    ServiceItem(
      id: 'SRV-02',
      name: 'AC Servicing',
      category: 'Appliance',
      description: 'Filter and coil wash',
      priceCents: 2900,
      durationMinutes: 60,
      isActive: false,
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
      () => nativeBridge.notifyServiceSaved(
        serviceId: any(named: 'serviceId'),
        isCreate: any(named: 'isCreate'),
      ),
    ).thenAnswer((_) async {});
    when(() => nativeBridge.reportError(any())).thenAnswer((_) async {});
  });

  tearDown(() async {
    await headerController.close();
  });

  blocTest<CatalogueBloc, CatalogueState>(
    'loads services on CatalogueStarted and updates live header from EventChannel',
    build: () {
      when(
        () => repository.fetchServices(query: any(named: 'query')),
      ).thenAnswer((_) async => sampleServices);
      return CatalogueBloc(repository: repository, nativeBridge: nativeBridge);
    },
    act: (bloc) async {
      bloc.add(const CatalogueStarted());
      await Future<void>.delayed(Duration.zero);
      headerController.add(
        const LiveHeaderStatus(isOnline: false, pendingCount: 7),
      );
    },
    expect: () => [
      const CatalogueState(status: CatalogueLoadStatus.loading),
      const CatalogueState(
        status: CatalogueLoadStatus.loaded,
        services: sampleServices,
      ),
      const CatalogueState(
        status: CatalogueLoadStatus.loaded,
        services: sampleServices,
        liveHeader: LiveHeaderStatus(isOnline: false, pendingCount: 7),
      ),
    ],
  );

  blocTest<CatalogueBloc, CatalogueState>(
    'toggling service notifies native MethodChannel onServiceSaved',
    build: () {
      when(
        () => repository.fetchServices(query: any(named: 'query')),
      ).thenAnswer((_) async => sampleServices);
      when(
        () => repository.setServiceActive(id: 'SRV-02', isActive: true),
      ).thenAnswer((_) async => sampleServices[1].copyWith(isActive: true));
      return CatalogueBloc(repository: repository, nativeBridge: nativeBridge);
    },
    seed: () => const CatalogueState(
      status: CatalogueLoadStatus.loaded,
      services: sampleServices,
    ),
    act: (bloc) => bloc.add(
      CatalogueServiceToggled(service: sampleServices[1], isActive: true),
    ),
    verify: (_) {
      verify(
        () => repository.setServiceActive(id: 'SRV-02', isActive: true),
      ).called(1);
      verify(
        () => nativeBridge.notifyServiceSaved(
          serviceId: 'SRV-02',
          isCreate: false,
        ),
      ).called(1);
    },
  );
}
