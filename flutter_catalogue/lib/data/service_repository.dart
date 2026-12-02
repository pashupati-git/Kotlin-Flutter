import 'dart:convert';

import 'package:equatable/equatable.dart';
import 'package:http/http.dart' as http;

import '../core/native_bridge.dart';

class ServiceItem extends Equatable {
  const ServiceItem({
    required this.id,
    required this.name,
    required this.category,
    required this.description,
    required this.priceCents,
    required this.durationMinutes,
    required this.isActive,
    this.updatedAtIso = '',
  });

  final String id;
  final String name;
  final String category;
  final String description;
  final int priceCents;
  final int durationMinutes;
  final bool isActive;
  final String updatedAtIso;

  String get formattedPrice => '\$${(priceCents / 100.0).toStringAsFixed(2)}';

  factory ServiceItem.fromJson(Map<String, dynamic> json) {
    return ServiceItem(
      id: json['id'] as String,
      name: json['name'] as String,
      category: (json['category'] as String?) ?? 'General',
      description: (json['description'] as String?) ?? '',
      priceCents: (json['price_cents'] as num).toInt(),
      durationMinutes: (json['duration_minutes'] as num).toInt(),
      isActive: (json['is_active'] as bool?) ?? true,
      updatedAtIso: (json['updated_at'] as String?) ?? '',
    );
  }

  ServiceItem copyWith({
    String? name,
    String? category,
    String? description,
    int? priceCents,
    int? durationMinutes,
    bool? isActive,
  }) {
    return ServiceItem(
      id: id,
      name: name ?? this.name,
      category: category ?? this.category,
      description: description ?? this.description,
      priceCents: priceCents ?? this.priceCents,
      durationMinutes: durationMinutes ?? this.durationMinutes,
      isActive: isActive ?? this.isActive,
      updatedAtIso: updatedAtIso,
    );
  }

  @override
  List<Object?> get props => [
    id,
    name,
    category,
    description,
    priceCents,
    durationMinutes,
    isActive,
    updatedAtIso,
  ];
}

class ServiceApiException implements Exception {
  ServiceApiException(this.statusCode, this.message);

  final int statusCode;
  final String message;

  @override
  String toString() => message;
}

abstract class ServiceRepository {
  Future<List<ServiceItem>> fetchServices({String query = '', int page = 1});
  Future<ServiceItem> createService({
    required String name,
    required String category,
    required String description,
    required int priceCents,
    required int durationMinutes,
    required bool isActive,
  });
  Future<ServiceItem> updateService({
    required String id,
    required String name,
    required String category,
    required String description,
    required int priceCents,
    required int durationMinutes,
    required bool isActive,
  });
  Future<ServiceItem> setServiceActive({
    required String id,
    required bool isActive,
  });
}

class HttpServiceRepository implements ServiceRepository {
  HttpServiceRepository({
    required NativeBridge nativeBridge,
    http.Client? client,
  }) : _nativeBridge = nativeBridge,
       _client = client ?? http.Client();

  final NativeBridge _nativeBridge;
  final http.Client _client;

  Future<Map<String, String>> _authHeaders(NativeAuthConfig config) async {
    return {
      'Content-Type': 'application/json',
      if (config.token.isNotEmpty) 'Authorization': 'Bearer ${config.token}',
    };
  }

  Uri _buildUri(String baseUrl, String path, [Map<String, String>? query]) {
    final normalized = baseUrl.endsWith('/') ? baseUrl : '$baseUrl/';
    final base = Uri.parse(normalized);
    return base.resolve(path).replace(queryParameters: query);
  }

  @override
  Future<List<ServiceItem>> fetchServices({
    String query = '',
    int page = 1,
  }) async {
    final config = await _nativeBridge.getAuthConfig();
    final uri = _buildUri(config.baseUrl, 'services', {
      'page': page.toString(),
      if (query.trim().isNotEmpty) 'q': query.trim(),
    });
    final response = await _client.get(uri, headers: await _authHeaders(config));
    _throwIfError(response);
    final decoded = jsonDecode(response.body) as Map<String, dynamic>;
    final rawItems = (decoded['items'] as List<dynamic>? ?? []);
    return rawItems
        .map((item) => ServiceItem.fromJson(item as Map<String, dynamic>))
        .toList();
  }

  @override
  Future<ServiceItem> createService({
    required String name,
    required String category,
    required String description,
    required int priceCents,
    required int durationMinutes,
    required bool isActive,
  }) async {
    final config = await _nativeBridge.getAuthConfig();
    final uri = _buildUri(config.baseUrl, 'services');
    final body = jsonEncode({
      'name': name,
      'category': category,
      'description': description,
      'price_cents': priceCents,
      'duration_minutes': durationMinutes,
      'is_active': isActive,
    });
    final response = await _client.post(
      uri,
      headers: await _authHeaders(config),
      body: body,
    );
    _throwIfError(response);
    return ServiceItem.fromJson(
      jsonDecode(response.body) as Map<String, dynamic>,
    );
  }

  @override
  Future<ServiceItem> updateService({
    required String id,
    required String name,
    required String category,
    required String description,
    required int priceCents,
    required int durationMinutes,
    required bool isActive,
  }) async {
    final config = await _nativeBridge.getAuthConfig();
    final uri = _buildUri(config.baseUrl, 'services/$id');
    final body = jsonEncode({
      'name': name,
      'category': category,
      'description': description,
      'price_cents': priceCents,
      'duration_minutes': durationMinutes,
      'is_active': isActive,
    });
    final response = await _client.put(
      uri,
      headers: await _authHeaders(config),
      body: body,
    );
    _throwIfError(response);
    return ServiceItem.fromJson(
      jsonDecode(response.body) as Map<String, dynamic>,
    );
  }

  @override
  Future<ServiceItem> setServiceActive({
    required String id,
    required bool isActive,
  }) async {
    final config = await _nativeBridge.getAuthConfig();
    final uri = _buildUri(config.baseUrl, 'services/$id/active');
    final body = jsonEncode({'is_active': isActive});
    final response = await _client.patch(
      uri,
      headers: await _authHeaders(config),
      body: body,
    );
    _throwIfError(response);
    return ServiceItem.fromJson(
      jsonDecode(response.body) as Map<String, dynamic>,
    );
  }

  void _throwIfError(http.Response response) {
    if (response.statusCode >= 200 && response.statusCode < 300) return;
    var message = 'Request failed (HTTP ${response.statusCode})';
    try {
      final decoded = jsonDecode(response.body) as Map<String, dynamic>;
      final parsedMessage = decoded['message'] as String?;
      if (parsedMessage != null && parsedMessage.isNotEmpty) {
        message = parsedMessage;
      }
    } catch (_) {}
    throw ServiceApiException(response.statusCode, message);
  }
}
