# ESP32 Button Box

The ESP32 joins the same Wi-Fi network as the scoring laptop and TV. It sends button events to `POST /api/turns` on the scoring host.

Copy `include/firmware_config.h.example` to `include/firmware_config.h` and set your current Wi-Fi name/password, the laptop's LAN address, and a unique device ID. The local config file is git-ignored. Use the laptop's LAN address, not `localhost`.

GPIO 13 submits `TEAM_A_TURN`, GPIO 14 submits `TEAM_B_TURN`, and GPIO 27 submits `UNDO_TURN`. Buttons are active-low and connect between the GPIO and GND. Each accepted team turn adds one point; Undo restores the previous score pair.

Build and upload with PlatformIO. Open the serial monitor at 115200 baud to see Wi-Fi and HTTP status. A failed/offline post is reported in Serial and is not queued in this minimal development firmware.

While connected to Wi-Fi, the firmware posts a controller heartbeat every five seconds. The scoreboard reports the last device that submitted a turn or heartbeat as its current scoring controller and marks it disconnected if no contact arrives for 15 seconds.
