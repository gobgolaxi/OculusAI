<div align="center">
  <img src="https://oculusai.space/logo.png" alt="OculusAI" width="84" height="84" />
  <h1>OculusAI</h1>

  <p>
    <a href="https://github.com/gobgolaxi/OculusAI/releases/latest">
      <img src="https://img.shields.io/github/v/release/gobgolaxi/OculusAI?style=for-the-badge&color=6d5ef6&label=Release" alt="Release" />
    </a>
    <img src="https://img.shields.io/badge/Minecraft-1.16.5%20%E2%80%94%2026.3-2ea043?style=for-the-badge&logo=minecraft&logoColor=white" alt="Minecraft 1.16.5 - 26.3" />
    <img src="https://img.shields.io/badge/Platform-Paper%20%7C%20Folia-38bdf8?style=for-the-badge" alt="Paper and Folia" />
    <img src="https://img.shields.io/badge/OculusPacketAPI-Embedded-a855f7?style=for-the-badge" alt="OculusPacketAPI Embedded" />
  </p>

  <p>
    <a href="https://github.com/gobgolaxi/OculusAI/releases/latest"><strong>Скачать плагин</strong></a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/">Сайт и панель</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/benchmarks">Бенчмарки</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/stats">Статус</a>
    &nbsp;·&nbsp;
    <a href="https://oculusai.space/guide">Гайд</a>
  </p>
</div>

---

## установка

1. скачайте `.jar` со страницы [**Releases**](https://github.com/gobgolaxi/OculusAI/releases/latest):
2. положите файл в папку `plugins/` и запустите сервер.
3. в игре выполните команду `/ai connect` и откройте выданную ссылку на [oculusai.space](https://oculusai.space/)
4. на сайте нужно будет выбрать сервер и привязать к нему ваш сервер, нажать кнопку готово и античит будет подключен
---

## ⌨️ Команды

| Команда | Назначение |
|---|---|
| `/ai menu` | меню античита |
| `/ai about` | информация плагина |
| `/ai connect` | привязать сервер к аккаунту [oculusai.space](https://oculusai.space/) |
| `/ai prob <ник>` | включить/выключить просмотр вероятностей от модели |
| `/ai prob` | отключить Prob для всех игроков |
| `/ai profile <ник>` | профиль игрока |
| `/ai monitor` | отображение вероятностей в чате |
| `/ai profile [ник]` | история проверок игрока |
| `/ai history <ник>` | история детектов игрока |
| `/ai npc` | нпс |
| `/ai bypass <ник>` | включить / выключить обход античита для игрока |
| `/ai kick` / `/ai ban` | наказать игрока с античита |
| `/ai update` | проверить наличие новой версии |
| `/ai reload` | перезагрузить `config.yml` |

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

-  **Панель и тарифы:** [oculusai.space](https://oculusai.space/)
-  **Бенчмарки моделей:** [oculusai.space/benchmarks](https://oculusai.space/benchmarks)
-  **Статус сервиса:** [oculusai.space/stats](https://oculusai.space/stats)
-  **Документация:** [oculusai.space/guide](https://oculusai.space/guide)


## Сборка исходников

Плагин находится в `plugin/`, встроенный OculusPacketAPI — в `packetapi/`.
Из `plugin/`: `./gradlew shadowJar -PmcVersion=1.21.11`
(также поддержаны `1.16.5` и `26.2`). Java 21.

Диагностика стабильности и ограничения тестов: [STABILITY_ANALYSIS.md](plugin/STABILITY_ANALYSIS.md).
