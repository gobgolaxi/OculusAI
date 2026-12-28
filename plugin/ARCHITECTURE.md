# OculusAI Plugin Architecture

## 2.12.42 — только ML

В рабочую сборку входят Aim и Crystal. Пакетный движок, обычные проверки и CrystalPredict сохранены в `src/disabled/java` и компилируются только для тестов. Старые настройки не активируют эти проверки. Описание движка ниже относится к отключённому коду. Для моделей сохранены сбор пакетов и признак удара до появления кристалла.


Исходный код разделён по версиям Minecraft через Gradle source sets:
- `src/main/java` — общий код плагина (все версии).
- `src/v116/java` — адаптеры под Paper 1.16.5 (пакеты, NPC, HUD, ResourcePack).
- `src/v121/java` — адаптеры под Paper 1.21.11 / 26.2.
- `src/test/java` — юнит-тесты.

## Структура пакетов (`me.everyone.oculusai`)

Основные пакеты и их назначение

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

## Границы компонентов плагина

- `check.engine.CheckRegistry` создаёт проверки в порядке регистрации и заранее группирует их для обработки пакетов. Добавляйте новые проверки здесь. Массивы после создания нельзя менять. При перезагрузке `PacketCheckPipeline` заменяет реестр целиком. Оба прохода одного пакета используют один экземпляр реестра.
- `network.ApiClient` сохраняет публичный API и отвечает за транспортные настройки. `TrainingJobs` запускает обучение и опрашивает сервер с ключом, выбранным в начале операции. В тестах можно подменить отправку запросов, задержку и часы.
- `EventReports` формирует JSON событий. Поле `notify_webhook` относится только к оповещениям. `PredictionCooldown` хранит срок приостановки и число пропусков отдельно для каждого маршрута прогнозирования.

- `DashboardCommands` запрашивает команду, передаёт её на глобальный поток сервера и ждёт подтверждения. Адрес API и ключ фиксируются при запросе. Проверка разрешений и доступных команд остаётся в адаптере плагина.
- `MovementTimer` хранит баланс времени пакетов под блокировкой `CheckState`. Начальный запас составляет 1 секунду, дополнительный запас при задержке ограничен 4 секундами. Телепортация сбрасывает предыдущую отметку времени.
- `MeleeReach` и стандартный луч `MeleeHitbox` используют 3 блока. Для стандартного луча расширение ограничено 0.03 блока. При явной передаче длины луча `CombatHitboxA` сохраняет отдельные допуски для движения и компенсации задержки.
