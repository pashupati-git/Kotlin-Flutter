import 'package:equatable/equatable.dart';
import 'package:flutter/services.dart';

/// Auth and environment config retrieved in-memory from Kotlin via [MethodChannel].
///
/// Security Rule (Requirement 5):
/// Flutter MUST NOT store the JWT token on disk (no SharedPreferences/Hive/SecureStorage).
/// Each API call reads the fresh token on demand from the native Keystore-backed session.
class NativeAuthConfig extends Equatable {
  const NativeAuthConfig({
    required this.token,
    required this.baseUrl,
    required this.userName,
    required this.userRole,
  });

  final String token;
  final String baseUrl;
  final String userName;
  final String userRole;

  @override
  List<Object?> get props => [token, baseUrl, userName, userRole];
}

/// Real-time operational header metrics streamed from Kotlin via [EventChannel].
class LiveHeaderStatus extends Equatable {
  const LiveHeaderStatus({
    required this.isOnline,
    required this.pendingCount,
  });

  final bool isOnline;
  final int pendingCount;

  @override
  List<Object?> get props => [isOnline, pendingCount];
}

abstract class NativeBridge {
  Future<NativeAuthConfig> getAuthConfig();
  Stream<LiveHeaderStatus> observeLiveHeader();
  Future<void> notifyServiceSaved({
    required String serviceId,
    required bool isCreate,
  });
  Future<void> reportError(String message);
}

class PlatformNativeBridge implements NativeBridge {
  static const MethodChannel _methodChannel = MethodChannel(
    'com.fourteenzones.serveeasy/catalogue_bridge',
  );
  static const EventChannel _eventChannel = EventChannel(
    'com.fourteenzones.serveeasy/live_header',
  );

  @override
  Future<NativeAuthConfig> getAuthConfig() async {
    final result = await _methodChannel.invokeMapMethod<String, dynamic>(
      'getAuthConfig',
    );
    return NativeAuthConfig(
      token: (result?['token'] as String?) ?? '',
      baseUrl: (result?['baseUrl'] as String?) ?? 'http://127.0.0.1:8080/',
      userName: (result?['userName'] as String?) ?? '',
      userRole: (result?['userRole'] as String?) ?? '',
    );
  }

  @override
  Stream<LiveHeaderStatus> observeLiveHeader() {
    return _eventChannel.receiveBroadcastStream().map((dynamic event) {
      if (event is Map) {
        return LiveHeaderStatus(
          isOnline: (event['isOnline'] as bool?) ?? true,
          pendingCount: (event['pendingCount'] as int?) ?? 0,
        );
      }
      return const LiveHeaderStatus(isOnline: true, pendingCount: 0);
    });
  }

  @override
  Future<void> notifyServiceSaved({
    required String serviceId,
    required bool isCreate,
  }) async {
    await _methodChannel.invokeMethod<void>('onServiceSaved', {
      'serviceId': serviceId,
      'isCreate': isCreate,
    });
  }

  @override
  Future<void> reportError(String message) async {
    await _methodChannel.invokeMethod<void>('reportError', {
      'message': message,
    });
  }
}
