#include <Arduino.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <WiFi.h>
#include <string.h>

#if __has_include("firmware_config.h")
#include "firmware_config.h"
#endif

#ifndef CB_WIFI_SSID
#define CB_WIFI_SSID ""
#endif

#ifndef CB_WIFI_PASSWORD
#define CB_WIFI_PASSWORD ""
#endif

#ifndef CB_API_BASE_URL
#define CB_API_BASE_URL ""
#endif

#ifndef CB_DEVICE_ID
#define CB_DEVICE_ID "board-01"
#endif

namespace {
constexpr unsigned long DEBOUNCE_MS = 50;
constexpr unsigned long ACTION_COOLDOWN_MS = 350;
constexpr unsigned long HTTP_TIMEOUT_MS = 2500;
constexpr unsigned long WIFI_RETRY_MS = 10000;
constexpr unsigned long HEARTBEAT_INTERVAL_MS = 5000;

struct ButtonState {
	uint8_t pin;
	const char* action;
	bool lastReading;
	bool stableState;
	unsigned long lastChangeAt;
};

ButtonState buttons[] = {
	{13, "TEAM_A_TURN", HIGH, HIGH, 0},
	{14, "TEAM_B_TURN", HIGH, HIGH, 0},
	{27, "UNDO_TURN", HIGH, HIGH, 0},
};

Preferences preferences;
uint32_t sequenceNo = 0;
unsigned long lastActionAt = 0;
unsigned long nextWifiAttemptAt = 0;
unsigned long lastHeartbeatAt = 0;
bool hasAcceptedAction = false;
int lastLoggedWiFiStatus = -1;

bool hasNetworkConfig() {
	return strlen(CB_WIFI_SSID) > 0 && strlen(CB_API_BASE_URL) > 0;
}

const char* wifiStatusName(int status) {
	switch (status) {
		case WL_IDLE_STATUS:
			return "idle";
		case WL_NO_SSID_AVAIL:
			return "SSID not found (check 2.4 GHz network name)";
		case WL_SCAN_COMPLETED:
			return "scan complete";
		case WL_CONNECTED:
			return "connected";
		case WL_CONNECT_FAILED:
			return "connection/authentication failed";
		case WL_CONNECTION_LOST:
			return "connection lost";
		case WL_DISCONNECTED:
			return "disconnected";
		default:
			return "unknown";
	}
}

void logWiFiStatus() {
	const int status = static_cast<int>(WiFi.status());
	if (status == lastLoggedWiFiStatus) {
		return;
	}
	lastLoggedWiFiStatus = status;
	Serial.printf("Wi-Fi status: %s (%d)\n", wifiStatusName(status), status);
	if (status == WL_CONNECTED) {
		Serial.print("ESP32 IP: ");
		Serial.println(WiFi.localIP());
		Serial.print("Router gateway: ");
		Serial.println(WiFi.gatewayIP());
		Serial.printf("Signal strength: %d dBm\n", WiFi.RSSI());
	}
}

void maintainWiFi(unsigned long now) {
	if (!hasNetworkConfig() || WiFi.status() == WL_CONNECTED || now < nextWifiAttemptAt) {
		return;
	}

	Serial.println("Connecting to configured Wi-Fi...");
	WiFi.reconnect();
	nextWifiAttemptAt = now + WIFI_RETRY_MS;
}

int postJson(const String& endpointPath, char* payload) {
	String endpoint = CB_API_BASE_URL;
	while (endpoint.endsWith("/")) {
		endpoint.remove(endpoint.length() - 1);
	}
	endpoint += endpointPath;

	WiFiClient client;
	HTTPClient http;
	http.setTimeout(HTTP_TIMEOUT_MS);
	if (!http.begin(client, endpoint)) {
		return -1;
	}
	http.addHeader("Content-Type", "application/json");
	const int status = http.POST(reinterpret_cast<uint8_t*>(payload), strlen(payload));
	http.end();
	return status;
}

void postHeartbeat() {
	char payload[96];
	snprintf(payload, sizeof(payload), "{\"deviceId\":\"%s\"}", CB_DEVICE_ID);
	const int status = postJson("/api/devices/heartbeat", payload);
	if (status < 200 || status >= 300) {
		Serial.printf("Heartbeat failed (HTTP %d)\n", status);
	}
}

bool postTurn(const char* action) {
	if (WiFi.status() != WL_CONNECTED) {
		Serial.println("Turn not sent: Wi-Fi is not connected");
		return false;
	}

	sequenceNo++;
	if (sequenceNo == 0) {
		sequenceNo = 1;
	}
	preferences.putUInt("seq", sequenceNo);

	char payload[192];
	snprintf(
			payload,
			sizeof(payload),
			"{\"deviceId\":\"%s\",\"eventId\":\"%s-%lu\",\"seqNo\":%lu,\"action\":\"%s\"}",
			CB_DEVICE_ID,
			CB_DEVICE_ID,
			static_cast<unsigned long>(sequenceNo),
			static_cast<unsigned long>(sequenceNo),
			action);

	const int status = postJson("/api/turns", payload);

	if (status >= 200 && status < 300) {
		Serial.printf("Sent %s (HTTP %d)\n", action, status);
		return true;
	}

	Serial.printf("Could not send %s (HTTP %d)\n", action, status);
	return false;
}

void readButtons(unsigned long now) {
	for (ButtonState& button : buttons) {
		const bool reading = digitalRead(button.pin);
		if (reading != button.lastReading) {
			button.lastReading = reading;
			button.lastChangeAt = now;
		}

		if (reading != button.stableState && now - button.lastChangeAt >= DEBOUNCE_MS) {
			button.stableState = reading;
			if (button.stableState == LOW) {
				if (!hasAcceptedAction || now - lastActionAt >= ACTION_COOLDOWN_MS) {
					postTurn(button.action);
					lastActionAt = now;
					hasAcceptedAction = true;
				}
			}
		}
	}
}
}

void setup() {
	Serial.begin(115200);
	for (ButtonState& button : buttons) {
		pinMode(button.pin, INPUT_PULLUP);
	}

	preferences.begin("cb-button", false);
	sequenceNo = preferences.getUInt("seq", 0);

	if (hasNetworkConfig()) {
		WiFi.mode(WIFI_STA);
		WiFi.setAutoReconnect(true);
		WiFi.begin(CB_WIFI_SSID, CB_WIFI_PASSWORD);
		nextWifiAttemptAt = millis() + WIFI_RETRY_MS;
		Serial.printf("Joining Wi-Fi; device ID: %s\n", CB_DEVICE_ID);
	} else {
		Serial.println("Configure Wi-Fi and API values in include/firmware_config.h");
	}
}

void loop() {
	const unsigned long now = millis();
	logWiFiStatus();
	maintainWiFi(now);
	if (WiFi.status() == WL_CONNECTED
			&& (lastHeartbeatAt == 0 || now - lastHeartbeatAt >= HEARTBEAT_INTERVAL_MS)) {
		postHeartbeat();
		lastHeartbeatAt = now;
	}
	readButtons(now);
}
