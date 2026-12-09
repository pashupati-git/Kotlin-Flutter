import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:material_ui/material_ui.dart';

import 'bloc/catalogue_bloc.dart';
import 'core/native_bridge.dart';
import 'data/service_repository.dart';
import 'ui/service_list_screen.dart';

//This is the main file
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  final nativeBridge = PlatformNativeBridge();
  final repository = HttpServiceRepository(nativeBridge: nativeBridge);
  runApp(
    ServeEasyCatalogueApp(nativeBridge: nativeBridge, repository: repository),
  );
}

class ServeEasyCatalogueApp extends StatelessWidget {
  const ServeEasyCatalogueApp({
    super.key,
    required this.nativeBridge,
    required this.repository,
  });

  final NativeBridge nativeBridge;
  final ServiceRepository repository;

  @override
  Widget build(BuildContext context) {
    const seedColor = Color(0xFF0F6B5E);
    return BlocProvider(
      create: (_) =>
          CatalogueBloc(repository: repository, nativeBridge: nativeBridge)
            ..add(const CatalogueStarted()),
      child: MaterialApp(
        title: 'ServeEasy Service Catalogue',
        debugShowCheckedModeBanner: false,
        theme: ThemeData(
          useMaterial3: true,
          colorScheme: ColorScheme.fromSeed(
            seedColor: seedColor,
            brightness: Brightness.light,
          ),
        ),
        darkTheme: ThemeData(
          useMaterial3: true,
          colorScheme: ColorScheme.fromSeed(
            seedColor: seedColor,
            brightness: Brightness.dark,
          ),
        ),
        home: const ServiceListScreen(),
      ),
    );
  }
}
