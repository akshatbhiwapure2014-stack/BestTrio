# BestTrio (Paper 1.21.11 / Java 21)

## Build
1. Install JDK 21 and Maven.
2. Open this folder in IntelliJ IDEA as a Maven project.
3. Run `mvn clean package`.
4. Copy `target/BestTrio-1.0.0.jar` into your Paper server's `plugins/` folder.
5. Restart the server.

## Commands
- `/besttrio help`
- `/besttrio give <reachhelmet|infernochestplate|orbitleggings|flightboots> [player]`
- `/besttrio give all <player>`
- `/besttrio Armours start|stop`
- `/besttrio SMP border start|stop|open`
- `/besttrio grace start <5min|10min|15min|30min>` and `/besttrio grace stop`
- `/besttrio reload`

All player command execution and suggestions are restricted to OPs. Console can run administrative commands.

## Important implementation notes
- RGB is implemented as a cycling particle aura; Paper's standard API cannot recolour the worn vanilla armour texture.
- Vanilla attack reach cannot be extended by the Paper API alone; the helmet's actual client-side reach extension requires a compatible client mod/protocol solution. The current build does not falsely claim that vanilla reach has changed.
- Orbital Strike is scaffolded as a command/ability extension point; the full targeted TNT bombardment sequence, strict 8x8-chunk clipping, explosion block-boundary enforcement, WorldGuard integration, persistent cooldown storage, and offline-inventory cleanup are not implemented in this first build.
- Grace and border runtime settings are basic; border previous-state persistence and graceful restart recovery need further implementation.
- Flight activates on the first jump event while wearing boots, not a separate double-jump detector.
- Recipe registration uses the exact patterns/materials in the supplied prompt. Recipes are enabled when Armours SMP is running.
- Test on a staging server and back up worlds before enabling destructive TNT/block-damage features.
