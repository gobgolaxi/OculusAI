<div align="center">
  <img src="https://oculusai.space/logo.png" alt="OculusAI" width="84" height="84" />
  <h1>OculusAI</h1>
  <p><strong>Нейросетевой античит для Minecraft Java (Paper · Purpur · Folia)</strong></p>

  <p>
    <a href="https://github.com/gobgolaxi/OculusAI/releases/latest">
      <img src="https://img.shields.io/github/v/release/gobgolaxi/OculusAI?style=for-the-badge&color=6d5ef6&label=Release" alt="Release" />
    </a>
    <img src="https://img.shields.io/badge/Minecraft-1.16.5%20%E2%80%94%2026.3-2ea043?style=for-the-badge&logo=minecraft&logoColor=white" alt="Minecraft 1.16.5 - 26.3" />
    <img src="https://img.shields.io/badge/Platform-Paper%20%7C%20Folia-38bdf8?style=for-the-badge" alt="Paper and Folia" />
    <img src="https://img.shields.io/badge/ProtocolLib-Embedded-a855f7?style=for-the-badge" alt="ProtocolLib Embedded" />
  </p>

  <p>
    <a href="https://github.com/gobgolaxi/OculusAI/releases/latest"><strong>⬇ Скачать плагин</strong></a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/">🌐 Сайт и панель</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/benchmarks">📊 Бенчмарки</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/stats">📈 Статус</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/guide">📖 Гайд</a>
  </p>
</div>

---

## ✨ Возможности

| Модуль | Описание |
|---|---|
| 🧠 **ML Aim & Crystal** | Нейросетевой анализ движений прицела в PvP и боёв с кристаллами (`Oculus Pro`, `Oculus Fast`, `Oculus Dev`, `Crystal`) с раздельными порогами алерта и наказания. |
| 📦 **Встроенный ProtocolLib** | Не нужно искать и качать зависимости вручную — плагин сам распакует и подключит нужный `ProtocolLib`, если его нет на сервере. |
| 🔄 **Автообновление** | Плагин автоматически проверяет новые релизы, сверяет SHA-256 и подготавливает обновление в `plugins/update/` к следующему рестарту. |
| 🎬 **3D-реплеи в браузере** | При наказании сохраняются последние 8 секунд боя, ландшафт вдоль пути игрока, удары, кристаллы и график буфера. |
| 🖥 **Категоризированное GUI-меню** | Удобное меню `/ai menu`, разделённое по категориям: **Наблюдение**, **Защита**, **Интерфейс**, **Инструменты**. |
| ⚡ **Полная поддержка Folia** | Нативная работа по региональным потокам: анализ, голограммы, AlwaysProb, NPC, слежка и реплеи. |

---

## 🚀 Быстрая установка

1. Скачайте подходящий `.jar` со страницы [**Releases**](https://github.com/gobgolaxi/OculusAI/releases/latest):
   - **`OculusAI-*-1.21.11.jar`** — для серверов `1.21.x` (Java 21)
   - **`OculusAI-*-1.16.5.jar`** — для серверов `1.16.5 – 1.20.x` (Java 16+)
   - **`OculusAI-*-26.3.jar`** — для серверов `26.x`
2. Положите файл в папку `plugins/` и запустите сервер.
3. В игре выполните `/ai connect` и откройте выданную ссылку на [oculusai.space](https://oculusai.space/) — ключ и IP сервера привяжутся автоматически.
4. Откройте `/ai menu` для настройки проверок, наказаний и интерфейса.

> 💡 Пока API-ключ не подключён, плагин напоминает о привязке через `/ai connect` в консоль и чат администраторам.

---

## ⌨️ Команды

| Команда | Назначение |
|---|---|
| `/ai menu` | Открыть главное меню настроек по категориям |
| `/ai about` | Информация о плагине, теме, версии, активной модели и API |
| `/ai connect` | Привязать сервер к аккаунту [oculusai.space](https://oculusai.space/) |
| `/ai prob <ник>` | Включить / выключить живой Prob (чередует `[Aim]` и `[Crystal]`) |
| `/ai prob` | Отключить Prob для всех игроков |
| `/ai profile <ник>` | Профиль игрока: клиент, пинг, сенса, буфер, оценка и топ-3 |
| `/ai monitor` | Живая лента PvP (Aim и Crystal) |
| `/ai journal` | Журнал подозрительных сработок |
| `/ai history <ник>` | История детектов игрока |
| `/ai npc` | Заспавнить или убрать спарринг-манекен (вкл/выкл) |
| `/ai bypass <ник>` | Включить / выключить обход античита для игрока |
| `/ai kick` / `/ai ban` | Наказать игрока с анимацией античита |
| `/ai update` | Проверить наличие новой версии |
| `/ai reload` | Перезагрузить `config.yml` |

**Права:** `oculusai.command`, `oculusai.alerts`, `oculusai.journal`, `oculusai.alwaysprob`, `oculusai.npc`, `oculusai.data`, `oculusai.connect`, `oculusai.bypass`, `oculusai.punish`.

---

## 🛠 Сборка из исходников

```bash
# Paper / Folia 1.21.x (Java 21)
./gradlew shadowJar -PmcVersion=1.21.11

# Paper 1.16.5 – 1.20.x (Java 16 bytecode)
./gradlew shadowJar -PmcVersion=1.16.5

# Paper 26.x
./gradlew shadowJar -PmcVersion=26.3
```

---

## 🔗 Ссылки

- 🌐 **Панель и тарифы:** [oculusai.space](https://oculusai.space/)
- 📊 **Бенчмарки моделей:** [oculusai.space/benchmarks](https://oculusai.space/benchmarks)
- 📈 **Статус сервиса:** [oculusai.space/stats](https://oculusai.space/stats)
- 📖 **Документация:** [oculusai.space/guide](https://oculusai.space/guide)
