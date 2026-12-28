# AI Chess Mentor 0.6 Native

Android: DroidFish + Stockfish 16.1 (NNUE) + Mentor. This repository is a build staging area; the original source archive retains its upstream license and notices.

## Build
Publish a GitHub release tagged `source-0.6` with the original asset `AI_Chess_Mentor_0.6_GitHub_Actions.zip`. The build workflow verifies the archive checksum, builds the native APK and validates the signature, Stockfish ELF binaries and NNUE hashes. Download the resulting artifact under Actions. The APK is debug-signed; no private keys or credentials should be uploaded. Android device runtime tests remain necessary.
