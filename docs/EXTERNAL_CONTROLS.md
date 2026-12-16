# Optional external input and display

Keyboard: A/D move, I/J/K/L aim, Space jumps, and E uses the selected tool. Gamepad: use the left stick or D-pad to move, right stick to aim, A to jump, and right shoulder to use. Standard Android event sources and centered AXIS_RX/RY or AXIS_Z/RZ are accepted; controller-specific layouts may vary. Gamepad input does not use Bluetooth discovery or permissions and the game does not store device IDs. One active Android device owns gamepad state. Leaving the game surface, losing focus, or disconnecting clears held inputs.

**Info → Controls** also has immersive system bars and a compact-screen-only landscape preference. Larger windows and multi-window leave orientation to Android. Cutout and mandatory swipe insets remain reserved, and fold/thumb geometry refreshes without moving the saved player. Production behavior does not force full-screen modes or orientation if the options are off.

Compiled app and Android test source with Android API 35. No physical Bluetooth, Fold posture, or Tensor claims; each still needs hands-on device qualification. See [Android controller input](https://developer.android.com/develop/ui/views/touch-and-input/game-controllers/controller-input).
