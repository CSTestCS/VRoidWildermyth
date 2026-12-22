# VRoid Avatars for Wildermyth

Shows chosen heroes as live 3D VRoid avatars (`.vrm`) in battles, on portraits and in comics. Each hero can have
their own avatar, avatars can play your Mixamo animations, and one key switches them on or off while playing.

Installing, keys and animation file names: [package/VRoidAvatars/READ ME.txt](package/VRoidAvatars/READ%20ME.txt).

## Status

The first version is confirmed to work in the Steam game. Recognising heroes by name and traits, and items in hands, are
so far tested outside it: with the game's real skeleton, battlefield and portrait drawing code, the hooks installed, and
made-up item pictures, on Java 8 and 21 with the game's versions of libGDX and LWJGL.

## How it works

- `config.json` starts `vroidmyth.Launcher`, which adds calls to four game methods in memory (`Patcher`) and then
  starts the game. Game files are not changed. If a method is missing after an update, the game starts without the mod.
- Every hero the game draws goes through one method, `SkeletonMeshRenderer.draw`. For heroes with an avatar, `Figure`
  renders the avatar to a texture and hands it to the game as if it were the hero's artwork, so lighting, fading and
  position are the game's own.
- `Roster` decides who a hero is. The game gives every copy of a hero (character sheet, promotion, comic) a new random
  ID, so heroes are matched by full name plus sex, origin, anecdote, motivation and strongest personality traits, of
  which half may differ. The game's ID is only used to follow a hero through a change of name.
- `Gear` finds what the drawn copy holds and builds a picture from the game's own item layers; `engine/Prop` puts it in
  the fist, turned about its length to face the viewer.
- `Actions` maps the game's animation scripts and comic expressions to animation files and VRM expressions.
- `engine/` loads VRM 0.x and 1.0 and Mixamo FBX files, and does posing, hair physics and toon shading.

Not supported: armor and transformations on avatars.

## Building

`sh build.sh <wildermyth.jar> <libraries> <output>` compiles against your own copy of the game, and `vroidmyth.Pack`
makes `VRoidAvatars.jar`. `src/stubs` stands in for game classes at compile time and is never shipped. `StubGen` writes
the further placeholders that `GameTest` needs. No game files belong in this repository.

ASM is included in the mod's jar under its own licence (`package/asm-license.txt`).
