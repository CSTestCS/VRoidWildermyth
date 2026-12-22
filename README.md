# VRoid avatars for Wildermyth

Replaces chosen heroes with live 3D VRoid avatars, animated with your own Mixamo files.

**Status: not playable yet.** The avatar engine works on its own; the connection to the game is still to be written.

Working and tested outside the game (`src/main/java/vroidmyth/engine`):
- VRM 0.x and 1.0 files from VRoid Studio: toon shading, outlines, facial expressions, blinking, hair and cloth movement
- Mixamo "FBX Binary" animations, retargeted to any avatar, with crossfades
- A built-in idle for when no animation is supplied
- Drawing to a transparent texture, restoring the OpenGL state it changes

Still to do:
- Hook the game's hero drawing, in combat and in comics
- Choose an avatar per hero in the game, and a key to turn avatars on and off
- Map game actions (walk, attack, hit...) to animation files
- Package it so that installing means copying files

`src/test` holds `RenderTest`, which draws a contact sheet from an avatar and an animation.
The code targets Java 8 and libGDX, which the game itself uses. No game files belong in this repository.
