import 'dart:async';

import 'package:equatable/equatable.dart';
import 'package:flutter_bloc/flutter_bloc.dart';

import '../core/native_bridge.dart';
import '../data/service_repository.dart';

sealed class CatalogueEvent extends Equatable {
  const CatalogueEvent();

  @override
  List<Object?> get props => [];
}

final class CatalogueStarted extends CatalogueEvent {
  const CatalogueStarted();
}

final class CatalogueRefreshed extends CatalogueEvent {
  const CatalogueRefreshed();
}

final class CatalogueSearchChanged extends CatalogueEvent {
  const CatalogueSearchChanged(this.query);
  final String query;

  @override
  List<Object?> get props => [query];
}

final class CatalogueServiceToggled extends CatalogueEvent {
  const CatalogueServiceToggled({required this.service, required this.isActive});
  final ServiceItem service;
  final bool isActive;

  @override
  List<Object?> get props => [service, isActive];
}

final class CatalogueServiceSaved extends CatalogueEvent {
  const CatalogueServiceSaved({
    this.existingId,
    required this.name,
    required this.category,
    required this.description,
    required this.priceCents,
    required this.durationMinutes,
    required this.isActive,
  });

  final String? existingId;
  final String name;
  final String category;
  final String description;
  final int priceCents;
  final int durationMinutes;
  final bool isActive;

  @override
  List<Object?> get props => [
    existingId,
    name,
    category,
    description,
    priceCents,
    durationMinutes,
    isActive,
  ];
}

final class _CatalogueHeaderUpdated extends CatalogueEvent {
  const _CatalogueHeaderUpdated(this.header);
  final LiveHeaderStatus header;

  @override
  List<Object?> get props => [header];
}

enum CatalogueLoadStatus { initial, loading, loaded, failure }

class CatalogueState extends Equatable {
  const CatalogueState({
    this.status = CatalogueLoadStatus.initial,
    this.services = const [],
    this.searchQuery = '',
    this.liveHeader = const LiveHeaderStatus(isOnline: true, pendingCount: 0),
    this.isSaving = false,
    this.errorMessage,
    this.lastSavedCount = 0,
  });

  final CatalogueLoadStatus status;
  final List<ServiceItem> services;
  final String searchQuery;
  final LiveHeaderStatus liveHeader;
  final bool isSaving;
  final String? errorMessage;
  final int lastSavedCount;

  CatalogueState copyWith({
    CatalogueLoadStatus? status,
    List<ServiceItem>? services,
    String? searchQuery,
    LiveHeaderStatus? liveHeader,
    bool? isSaving,
    String? errorMessage,
    bool clearError = false,
    int? lastSavedCount,
  }) {
    return CatalogueState(
      status: status ?? this.status,
      services: services ?? this.services,
      searchQuery: searchQuery ?? this.searchQuery,
      liveHeader: liveHeader ?? this.liveHeader,
      isSaving: isSaving ?? this.isSaving,
      errorMessage: clearError ? null : (errorMessage ?? this.errorMessage),
      lastSavedCount: lastSavedCount ?? this.lastSavedCount,
    );
  }

  @override
  List<Object?> get props => [
    status,
    services,
    searchQuery,
    liveHeader,
    isSaving,
    errorMessage,
    lastSavedCount,
  ];
}

/// Manages Service Catalogue state using the BLoC pattern:
/// - Predictable unidirectional Event -> State transitions
/// - Cleanly separates Kotlin MethodChannel/EventChannel I/O from widgets
/// - Easy deterministic testing via `bloc_test`
class CatalogueBloc extends Bloc<CatalogueEvent, CatalogueState> {
  CatalogueBloc({
    required ServiceRepository repository,
    required NativeBridge nativeBridge,
  }) : _repository = repository,
       _nativeBridge = nativeBridge,
       super(const CatalogueState()) {
    on<CatalogueStarted>(_onStarted);
    on<CatalogueRefreshed>(_onRefreshed);
    on<CatalogueSearchChanged>(_onSearchChanged);
    on<CatalogueServiceToggled>(_onServiceToggled);
    on<CatalogueServiceSaved>(_onServiceSaved);
    on<_CatalogueHeaderUpdated>(_onHeaderUpdated);
  }

  final ServiceRepository _repository;
  final NativeBridge _nativeBridge;
  StreamSubscription<LiveHeaderStatus>? _headerSubscription;

  Future<void> _onStarted(
    CatalogueStarted event,
    Emitter<CatalogueState> emit,
  ) async {
    await _headerSubscription?.cancel();
    _headerSubscription = _nativeBridge.observeLiveHeader().listen(
      (header) => add(_CatalogueHeaderUpdated(header)),
      onError: (_) {},
    );
    await _loadServices(emit, query: state.searchQuery);
  }

  Future<void> _onRefreshed(
    CatalogueRefreshed event,
    Emitter<CatalogueState> emit,
  ) async {
    await _loadServices(emit, query: state.searchQuery);
  }

  Future<void> _onSearchChanged(
    CatalogueSearchChanged event,
    Emitter<CatalogueState> emit,
  ) async {
    emit(state.copyWith(searchQuery: event.query, clearError: true));
    await _loadServices(emit, query: event.query);
  }

  Future<void> _onServiceToggled(
    CatalogueServiceToggled event,
    Emitter<CatalogueState> emit,
  ) async {
    final previousList = state.services;
    final optimistic = previousList
        .map(
          (item) => item.id == event.service.id
              ? item.copyWith(isActive: event.isActive)
              : item,
        )
        .toList();
    emit(state.copyWith(services: optimistic, clearError: true));

    try {
      final updated = await _repository.setServiceActive(
        id: event.service.id,
        isActive: event.isActive,
      );
      final synced = state.services
          .map((item) => item.id == updated.id ? updated : item)
          .toList();
      emit(
        state.copyWith(
          services: synced,
          lastSavedCount: state.lastSavedCount + 1,
        ),
      );
      await _nativeBridge.notifyServiceSaved(
        serviceId: updated.id,
        isCreate: false,
      );
    } catch (err) {
      await _nativeBridge.reportError('Toggle service failed: $err');
      emit(
        state.copyWith(
          services: previousList,
          errorMessage: err.toString(),
        ),
      );
    }
  }

  Future<void> _onServiceSaved(
    CatalogueServiceSaved event,
    Emitter<CatalogueState> emit,
  ) async {
    emit(state.copyWith(isSaving: true, clearError: true));
    try {
      final isCreate = event.existingId == null;
      final saved = isCreate
          ? await _repository.createService(
              name: event.name,
              category: event.category,
              description: event.description,
              priceCents: event.priceCents,
              durationMinutes: event.durationMinutes,
              isActive: event.isActive,
            )
          : await _repository.updateService(
              id: event.existingId!,
              name: event.name,
              category: event.category,
              description: event.description,
              priceCents: event.priceCents,
              durationMinutes: event.durationMinutes,
              isActive: event.isActive,
            );

      await _nativeBridge.notifyServiceSaved(
        serviceId: saved.id,
        isCreate: isCreate,
      );

      final refreshed = await _repository.fetchServices(query: state.searchQuery);
      emit(
        state.copyWith(
          status: CatalogueLoadStatus.loaded,
          services: refreshed,
          isSaving: false,
          lastSavedCount: state.lastSavedCount + 1,
        ),
      );
    } catch (err) {
      await _nativeBridge.reportError('Save service failed: $err');
      emit(
        state.copyWith(
          isSaving: false,
          errorMessage: err.toString(),
        ),
      );
    }
  }

  void _onHeaderUpdated(
    _CatalogueHeaderUpdated event,
    Emitter<CatalogueState> emit,
  ) {
    emit(state.copyWith(liveHeader: event.header));
  }

  Future<void> _loadServices(
    Emitter<CatalogueState> emit, {
    required String query,
  }) async {
    emit(state.copyWith(status: CatalogueLoadStatus.loading, clearError: true));
    try {
      final items = await _repository.fetchServices(query: query);
      emit(
        state.copyWith(
          status: CatalogueLoadStatus.loaded,
          services: items,
        ),
      );
    } catch (err) {
      await _nativeBridge.reportError('Load services failed: $err');
      emit(
        state.copyWith(
          status: CatalogueLoadStatus.failure,
          errorMessage: err.toString(),
        ),
      );
    }
  }

  @override
  Future<void> close() async {
    await _headerSubscription?.cancel();
    return super.close();
  }
}
