import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:material_ui/material_ui.dart';

import '../bloc/catalogue_bloc.dart';
import '../data/service_repository.dart';

class ServiceFormScreen extends StatefulWidget {
  const ServiceFormScreen({super.key, this.existingService});

  final ServiceItem? existingService;

  @override
  State<ServiceFormScreen> createState() => _ServiceFormScreenState();
}

class _ServiceFormScreenState extends State<ServiceFormScreen> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _nameController;
  late final TextEditingController _categoryController;
  late final TextEditingController _descriptionController;
  late final TextEditingController _priceController;
  late final TextEditingController _durationController;
  late bool _isActive;
  int _initialSavedCount = 0;

  @override
  void initState() {
    super.initState();
    final existing = widget.existingService;
    _nameController = TextEditingController(text: existing?.name ?? '');
    _categoryController = TextEditingController(
      text: existing?.category ?? 'Cleaning',
    );
    _descriptionController = TextEditingController(
      text: existing?.description ?? '',
    );
    _priceController = TextEditingController(
      text: existing != null
          ? (existing.priceCents / 100.0).toStringAsFixed(2)
          : '',
    );
    _durationController = TextEditingController(
      text: existing?.durationMinutes.toString() ?? '60',
    );
    _isActive = existing?.isActive ?? true;
    _initialSavedCount = context.read<CatalogueBloc>().state.lastSavedCount;
  }

  @override
  void dispose() {
    _nameController.dispose();
    _categoryController.dispose();
    _descriptionController.dispose();
    _priceController.dispose();
    _durationController.dispose();
    super.dispose();
  }

  void _submit() {
    if (!(_formKey.currentState?.validate() ?? false)) return;
    final priceDollars = double.parse(_priceController.text.trim());
    final priceCents = (priceDollars * 100).round();
    final durationMinutes = int.parse(_durationController.text.trim());

    context.read<CatalogueBloc>().add(
      CatalogueServiceSaved(
        existingId: widget.existingService?.id,
        name: _nameController.text.trim(),
        category: _categoryController.text.trim(),
        description: _descriptionController.text.trim(),
        priceCents: priceCents,
        durationMinutes: durationMinutes,
        isActive: _isActive,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final isEdit = widget.existingService != null;
    return BlocListener<CatalogueBloc, CatalogueState>(
      listenWhen: (prev, curr) =>
          curr.lastSavedCount > _initialSavedCount && !curr.isSaving,
      listener: (context, state) {
        Navigator.of(context).pop();
      },
      child: Scaffold(
        appBar: AppBar(title: Text(isEdit ? 'Edit Service' : 'Create Service')),
        body: BlocBuilder<CatalogueBloc, CatalogueState>(
          builder: (context, state) {
            return Form(
              key: _formKey,
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  TextFormField(
                    key: const Key('service_name_input'),
                    controller: _nameController,
                    decoration: const InputDecoration(
                      labelText: 'Service Name *',
                      border: OutlineInputBorder(),
                    ),
                    validator: (value) {
                      if (value == null || value.trim().length < 3) {
                        return 'Enter at least 3 characters.';
                      }
                      return null;
                    },
                  ),
                  const SizedBox(height: 14),
                  TextFormField(
                    key: const Key('service_category_input'),
                    controller: _categoryController,
                    decoration: const InputDecoration(
                      labelText: 'Category *',
                      border: OutlineInputBorder(),
                    ),
                    validator: (value) {
                      if (value == null || value.trim().isEmpty) {
                        return 'Category is required.';
                      }
                      return null;
                    },
                  ),
                  const SizedBox(height: 14),
                  Row(
                    children: [
                      Expanded(
                        child: TextFormField(
                          key: const Key('service_price_input'),
                          controller: _priceController,
                          keyboardType: const TextInputType.numberWithOptions(
                            decimal: true,
                          ),
                          decoration: const InputDecoration(
                            labelText: 'Price (USD) *',
                            border: OutlineInputBorder(),
                          ),
                          validator: (value) {
                            final parsed = double.tryParse(value?.trim() ?? '');
                            if (parsed == null || parsed <= 0) {
                              return 'Positive price';
                            }
                            return null;
                          },
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: TextFormField(
                          key: const Key('service_duration_input'),
                          controller: _durationController,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(
                            labelText: 'Duration (min) *',
                            border: OutlineInputBorder(),
                          ),
                          validator: (value) {
                            final parsed = int.tryParse(value?.trim() ?? '');
                            if (parsed == null || parsed <= 0) {
                              return 'Positive minutes';
                            }
                            return null;
                          },
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  TextFormField(
                    key: const Key('service_description_input'),
                    controller: _descriptionController,
                    maxLines: 3,
                    decoration: const InputDecoration(
                      labelText: 'Description',
                      border: OutlineInputBorder(),
                    ),
                  ),
                  const SizedBox(height: 10),
                  SwitchListTile(
                    title: const Text('Active immediately'),
                    value: _isActive,
                    onChanged: (value) => setState(() => _isActive = value),
                  ),
                  const SizedBox(height: 18),
                  FilledButton(
                    key: const Key('save_service_button'),
                    onPressed: state.isSaving ? null : _submit,
                    child: state.isSaving
                        ? const SizedBox(
                            height: 20,
                            width: 20,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : Text(isEdit ? 'Save Changes' : 'Create Service'),
                  ),
                ],
              ),
            );
          },
        ),
      ),
    );
  }
}
