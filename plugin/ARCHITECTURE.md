# OculusAI Plugin Architecture

Исходный код разделён по версиям Minecraft через Gradle source sets:
- `src/main/java` — общий код плагина (все версии).
- `src/v116/java` — адаптеры под Paper 1.16.5 (пакеты, NPC, HUD, ResourcePack).
- `src/v121/java` — адаптеры под Paper 1.21.11 / 26.2.
- `src/test/java` — юнит-тесты.

## Структура пакетов (`me.everyone.oculusai`)

Каждый пакет содержит от 2 до 8 классов — без перегруженных «свалок»:

```text
me.everyone.oculusai/
├── OculusAI.java                # Главный класс плагина, жизненный цикл сервисов
├── config/                      # Конфигурация (config.yml, локализации, миграции)
├── core/                        # Platform, Service, ServiceHost, ProtocolLibBootstrap
│   ├── threading/               # AsyncWorker, MainThread, TickLoop
│   └── text/                    # Msg, Sounds, Values
├── player/                      # PlayerData, PlayerRegistry, Players, Bypass, Listener
│   └── combat/                  # EntityTracker, MeleeHitbox, MeleeReach
├── network/                     # ApiClient, Webhooks, Updater, Telemetry
├── storage/                     # DatasetStore, ModNotesStore, History
│   └── replay/                  # Запись и воспроизведение реплеев боёв
├── ui/                          # Monitor, HUD, Sidebar, TabStyle, ResourcePack, Menus
│   └── menu/                    # Menu (базовый GUI), DashboardMenu
│       ├── checks/              # ChecksMenu, CheckSettingsMenu, ProtectionMenu, PunishmentMenu
│       ├── monitor/             # MonitoringMenu, PlayersMenu, HistoryMenu, SessionsMenu
│       └── tools/               # ToolsMenu, SettingsMenu, DummyMenu, NpcPlayersMenu
├── check/                       # Check, Checks, CheckResult, Alerts, Mitigation
│   ├── ml/                      # AimCheck, CombatCheck, CrystalCheck, CrystalPredictCheck, PlayerCheck, SentinelCheck
│   ├── engine/                  # PacketCheckPipeline, CheckState, PacketCheck, PacketFrame, FlagContext, ViolationTracker
│   │   ├── physics/             # SimulationEngine, MovementPhysics, MovementPrediction, PhysicsConstants, SetbackController, VehicleSimulator
│   │   └── world/               # EnvironmentSnapshot, WorldProbe
│   ├── impl/                    # Пакетные проверки:
│   │   ├── badpackets/          # BadPacketsA..H
│   │   ├── combat/              # Reach, Hitbox, Angle, Wall, Criticals
│   │   ├── packetorder/         # PacketOrderA..C, PacketLagA
│   │   ├── player/              # AutoTotem, InventoryMove/Swap, ItemDelay
│   │   └── simulation/          # SimulationA
│   └── punishment/              # Animations (ascend, vortex, lightning), KickCamera, BanCounter, Punishments
├── detection/                   # ML-подсистема:
│   ├── aim/                     # AimDetection, AimGeometry, AimTiming, AimVerdict, AimWindow
│   ├── feature/                 # FeatureExtractor, FeatureSchemas, FeatureVector, CritTiming
│   ├── sample/                  # RotationSample, RotationWindowCodec, AttackMoment
│   ├── stats/                   # MedianWindow, RunningStats, SuspicionBuffer
│   ├── crystal/                 # Анализ Crystal PvP
│   └── sentinel/                # Sentinel-детект
├── mod/                         # ModService (режим модерации, спектейт, скрытность)
├── npc/                         # Npc, Npcs, NpcOptions, NpcProtocol, PlayerInfoLayout
│   └── arena/                   # CitadelArena, ArenaAccess, ArenaPasswords, TestServer, ArenaGuide
└── command/                     # Commands, SubCommand
    ├── general/                 # about, help, menu, connect, reload, update
    ├── moderation/              # alerts, bypass, history, mod, profile, punish, verbose
    ├── ml/                      # ml, data, monitor, prob
    ├── crystal/                 # crystaldata, crystalmonitor, crystalprob
    ├── sentinel/                # sentinel, sentineldata
    └── npc/                     # npc, testworld
```

## Сборка и тесты

```powershell
.\gradlew.bat test
.\gradlew.bat shadowJar "-PmcVersion=1.21.11"
.\gradlew.bat shadowJar "-PmcVersion=1.16.5"
.\gradlew.bat shadowJar "-PmcVersion=26.2"
```
