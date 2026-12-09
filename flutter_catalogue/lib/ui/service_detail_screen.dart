import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:material_ui/material_ui.dart';

import '../bloc/catalogue_bloc.dart';
import '../data/service_repository.dart';
import 'service_form_screen.dart';

class ServiceDetailScreen extends StatelessWidget {
  const ServiceDetailScreen({super.key, required this.serviceId});

  final String serviceId;

  @override
  Widget build(BuildContext context) {
    return BlocBuilder<CatalogueBloc, CatalogueState>(
      builder: (context, state) {
        final service = state.services.cast<ServiceItem?>().firstWhere(
          (item) => item?.id == serviceId,
          orElse: () => null,
        );

        if (service == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('Service Detail')),
            body: const Center(child: Text('Service not found.')),
          );
        }

        return Scaffold(
          appBar: AppBar(
            title: Text(service.name),
            actions: [
              IconButton(
                tooltip: 'Edit service',
                onPressed: () {
                  Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => BlocProvider.value(
                        value: context.read<CatalogueBloc>(),
                        child: ServiceFormScreen(existingService: service),
                      ),
                    ),
                  );
                },
                icon: const Icon(Icons.edit),
              ),
            ],
          ),
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        service.category,
                        style: Theme.of(context).textTheme.labelLarge?.copyWith(
                          color: Theme.of(context).colorScheme.primary,
                        ),
                      ),
                      const SizedBox(height: 6),
                      Text(
                        service.name,
                        style: Theme.of(context).textTheme.headlineSmall
                            ?.copyWith(fontWeight: FontWeight.bold),
                      ),
                      const SizedBox(height: 12),
                      Row(
                        children: [
                          _MetricChip(
                            icon: Icons.attach_money,
                            label: service.formattedPrice,
                          ),
                          const SizedBox(width: 10),
                          _MetricChip(
                            icon: Icons.schedule,
                            label: '${service.durationMinutes} min',
                          ),
                        ],
                      ),
                      const Divider(height: 28),
                      Text(
                        'Description',
                        style: Theme.of(context).textTheme.titleSmall,
                      ),
                      const SizedBox(height: 6),
                      Text(
                        service.description.isEmpty
                            ? 'No description provided.'
                            : service.description,
                        style: Theme.of(context).textTheme.bodyMedium,
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 14),
              Card(
                child: SwitchListTile(
                  title: const Text('Service Active in Booking Flow'),
                  subtitle: Text(
                    service.isActive
                        ? 'Customers can currently book this service'
                        : 'Hidden from new customer bookings',
                  ),
                  value: service.isActive,
                  onChanged: (value) {
                    context.read<CatalogueBloc>().add(
                      CatalogueServiceToggled(
                        service: service,
                        isActive: value,
                      ),
                    );
                  },
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

class _MetricChip extends StatelessWidget {
  const _MetricChip({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) {
    return Chip(avatar: Icon(icon, size: 18), label: Text(label));
  }
}
