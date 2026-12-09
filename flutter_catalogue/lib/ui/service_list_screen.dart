import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:material_ui/material_ui.dart';

import '../bloc/catalogue_bloc.dart';
import '../core/native_bridge.dart';
import '../data/service_repository.dart';
import 'service_detail_screen.dart';
import 'service_form_screen.dart';

class ServiceListScreen extends StatefulWidget {
  const ServiceListScreen({super.key});

  @override
  State<ServiceListScreen> createState() => _ServiceListScreenState();
}

class _ServiceListScreenState extends State<ServiceListScreen> {
  final TextEditingController _searchController = TextEditingController();

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Service Catalogue'),
        actions: [
          IconButton(
            tooltip: 'Refresh services',
            onPressed: () =>
                context.read<CatalogueBloc>().add(const CatalogueRefreshed()),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        key: const Key('add_service_fab'),
        onPressed: () {
          Navigator.of(context).push(
            MaterialPageRoute<void>(
              builder: (_) => BlocProvider.value(
                value: context.read<CatalogueBloc>(),
                child: const ServiceFormScreen(),
              ),
            ),
          );
        },
        icon: const Icon(Icons.add),
        label: const Text('New Service'),
      ),
      body: BlocConsumer<CatalogueBloc, CatalogueState>(
        listenWhen: (prev, curr) =>
            (curr.errorMessage != null && curr.errorMessage != prev.errorMessage) ||
            curr.lastSavedCount > prev.lastSavedCount,
        listener: (context, state) {
          if (state.errorMessage != null) {
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(content: Text(state.errorMessage!)),
            );
          } else {
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(
                content: Text('Service saved & synced with native dashboard'),
                duration: Duration(seconds: 2),
              ),
            );
          }
        },
        builder: (context, state) {
          return Column(
            children: [
              _LiveNativeHeaderBanner(header: state.liveHeader),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 10, 16, 8),
                child: TextField(
                  key: const Key('service_search_field'),
                  controller: _searchController,
                  onChanged: (value) => context.read<CatalogueBloc>().add(
                    CatalogueSearchChanged(value),
                  ),
                  decoration: InputDecoration(
                    hintText: 'Search services by name or category...',
                    prefixIcon: const Icon(Icons.search),
                    suffixIcon: _searchController.text.isNotEmpty
                        ? IconButton(
                            onPressed: () {
                              _searchController.clear();
                              context.read<CatalogueBloc>().add(
                                const CatalogueSearchChanged(''),
                              );
                            },
                            icon: const Icon(Icons.clear),
                          )
                        : null,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                    ),
                    isDense: true,
                  ),
                ),
              ),
              Expanded(child: _buildBody(context, state)),
            ],
          );
        },
      ),
    );
  }

  Widget _buildBody(BuildContext context, CatalogueState state) {
    if (state.status == CatalogueLoadStatus.loading && state.services.isEmpty) {
      return const Center(child: CircularProgressIndicator());
    }

    if (state.status == CatalogueLoadStatus.failure && state.services.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.error_outline, size: 44),
              const SizedBox(height: 12),
              Text(
                state.errorMessage ?? 'Unable to load service catalogue.',
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: 12),
              FilledButton(
                onPressed: () => context.read<CatalogueBloc>().add(
                  const CatalogueRefreshed(),
                ),
                child: const Text('Retry'),
              ),
            ],
          ),
        ),
      );
    }

    if (state.services.isEmpty) {
      return const Center(child: Text('No services match your search.'));
    }

    return RefreshIndicator(
      onRefresh: () async {
        context.read<CatalogueBloc>().add(const CatalogueRefreshed());
      },
      child: ListView.separated(
        padding: const EdgeInsets.fromLTRB(16, 6, 16, 88),
        itemCount: state.services.length,
        separatorBuilder: (_, _) => const SizedBox(height: 10),
        itemBuilder: (context, index) {
          final service = state.services[index];
          return _ServiceCard(
            service: service,
            onTap: () {
              Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => BlocProvider.value(
                    value: context.read<CatalogueBloc>(),
                    child: ServiceDetailScreen(serviceId: service.id),
                  ),
                ),
              );
            },
            onToggleActive: (value) {
              context.read<CatalogueBloc>().add(
                CatalogueServiceToggled(service: service, isActive: value),
              );
            },
          );
        },
      ),
    );
  }
}

class _LiveNativeHeaderBanner extends StatelessWidget {
  const _LiveNativeHeaderBanner({required this.header});

  final LiveHeaderStatus header;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final onlineColor = header.isOnline ? Colors.green.shade700 : scheme.error;

    return Container(
      key: const Key('native_event_header'),
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
      color: scheme.surfaceContainerHighest.withValues(alpha: 0.6),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Row(
            children: [
              Icon(
                header.isOnline ? Icons.cloud_done : Icons.cloud_off,
                size: 16,
                color: onlineColor,
              ),
              const SizedBox(width: 6),
              Text(
                header.isOnline ? 'Online' : 'Offline',
                style: Theme.of(context).textTheme.labelMedium?.copyWith(
                  color: onlineColor,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
            decoration: BoxDecoration(
              color: scheme.primaryContainer,
              borderRadius: BorderRadius.circular(999),
            ),
            child: Text(
              'Pending Bookings Today: ${header.pendingCount}',
              style: Theme.of(context).textTheme.labelMedium?.copyWith(
                color: scheme.onPrimaryContainer,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _ServiceCard extends StatelessWidget {
  const _ServiceCard({
    required this.service,
    required this.onTap,
    required this.onToggleActive,
  });

  final ServiceItem service;
  final VoidCallback onTap;
  final ValueChanged<bool> onToggleActive;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Card(
      child: InkWell(
        borderRadius: BorderRadius.circular(12),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            service.name,
                            style: Theme.of(context).textTheme.titleMedium
                                ?.copyWith(fontWeight: FontWeight.w600),
                          ),
                        ),
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 8,
                            vertical: 2,
                          ),
                          decoration: BoxDecoration(
                            color: service.isActive
                                ? Colors.green.withValues(alpha: 0.14)
                                : scheme.surfaceContainerHighest,
                            borderRadius: BorderRadius.circular(6),
                          ),
                          child: Text(
                            service.isActive ? 'Active' : 'Inactive',
                            style: Theme.of(context).textTheme.labelSmall
                                ?.copyWith(
                                  color: service.isActive
                                      ? Colors.green.shade800
                                      : scheme.onSurfaceVariant,
                                  fontWeight: FontWeight.w600,
                                ),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 4),
                    Text(
                      '${service.category} · ${service.durationMinutes} min · ${service.formattedPrice}',
                      style: Theme.of(
                        context,
                      ).textTheme.bodySmall?.copyWith(color: scheme.primary),
                    ),
                    if (service.description.isNotEmpty) ...[
                      const SizedBox(height: 4),
                      Text(
                        service.description,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: scheme.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(width: 8),
              Switch(
                key: Key('toggle_${service.id}'),
                value: service.isActive,
                onChanged: onToggleActive,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
