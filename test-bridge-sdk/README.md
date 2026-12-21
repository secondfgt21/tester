# EPHS Authorized Test-Build Bridge SDK (Protocol v1)

## Why Gameplay Modifiers Are Locked on Retail Oopsie Croco

Android isolates every installed application in its own Linux UID/SELinux sandbox. A separate, non-root overlay app (`com.ephs.overlay`) cannot read or write another app's process memory. The retail build of `com.oopsie.croco.challenge.leisure.battle.game` does not export an authorized IPC service, so **EPHS Mod Menu** reports `NO AUTHORIZED INTERFACE` and keeps **One Hit Damage** and **Game Speed** disabled instead of faking toggles.

## How to Enable Both Modules in an Authorized Offline/Test Build

Drop the files in this folder into your authorized offline/test build of **Oopsie Croco**:

1. **Android side**:
   - Copy `android/EphsGameHooks.kt` and `android/EphsTestBridgeService.kt` into the game's Android module.
   - Merge `android/AndroidManifest-snippet.xml` into your **debug/offline** `AndroidManifest.xml` (do **not** ship exported test services in production/online builds).
   - Register your game's combat damage and time-scale callbacks via `EphsGameHooksRegistry.register(hooks)`.
2. **Unity games (optional)**:
   - Copy `unity/EphsBridgeUnityAdapter.cs` into your Unity project (`Assets/Scripts/Debug/`).
   - Set `verifiedMaxStableSpeed` to the highest multiplier you have actually tested without physics or animation breakage on target hardware.
   - Check `EphsBridgeUnityAdapter.IsOneHitDamageEnabled` inside your offline/test enemy damage handler.
3. **Connect from EPHS Mod Menu**:
   - Launch **EPHS Mod Menu**, start the floating overlay, and open the **MODS** tab (or tap **Refresh** on **HOME**).
   - `IpcTargetBridge` automatically discovers `com.oopsie.croco.challenge.leisure.battle.game.action.EPHS_TEST_BRIDGE`, binds via Android `Messenger`, completes the `MSG_HELLO` (protocol v1) handshake, and unlocks **One Hit Damage** and **Game Speed** (`1x`, `2x`, `4x`, `Max`) with live confirmed values.

## Protocol v1 Summary

- **Intent Action**: `com.oopsie.croco.challenge.leisure.battle.game.action.EPHS_TEST_BRIDGE`
- **Transport**: Android `Messenger` (`Message.what` + `Bundle` payload + `replyTo` + `request_id`)
- **Messages**:
  - `MSG_HELLO (1)` -> `MSG_HELLO_ACK (101)`: Negotiates `protocol_version = 1`, capability flags (`supports_one_hit`, `supports_game_speed`), `max_stable_speed`, `current_one_hit`, `current_speed`, and `build_tag`.
  - `MSG_SET_ONE_HIT_DAMAGE (2)` -> `MSG_OPERATION_RESULT (102)`: Applies `enabled` boolean and returns confirmed `current_one_hit`.
  - `MSG_SET_GAME_SPEED (3)` -> `MSG_OPERATION_RESULT (102)`: Applies `speed_multiplier` float (`>= 1.0f`, clamped to verified max) and returns confirmed `current_speed`.
  - `MSG_RESET_GAME_SPEED (4)` -> `MSG_OPERATION_RESULT (102)`: Restores `1.0f` normal speed and returns confirmed `current_speed`.
  - `MSG_QUERY_STATE (5)` -> `MSG_HELLO_ACK (101)`: Returns current live state snapshot.
