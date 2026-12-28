<p align="center">
  <img src="./anixq-banner.jpg" alt="AnixQ — Anime · Any Screen" width="100%">
</p>

<p align="center">
  <strong>Одно аниме-приложение для телефона, телевизора и компьютера.</strong><br>
  Каталог, удобный плеер, расписание и синхронизация прогресса.
</p>
<p align="center">
  <a href="https://qmurzik.github.io/AnixQ/"><strong>Официальный сайт</strong></a>
  &nbsp; · &nbsp; <a href="https://github.com/qmurzik/AnixQ/releases"><strong>Релизы</strong></a>
  &nbsp; · &nbsp; <a href="https://t.me/qmurzik_modding"><strong>Telegram</strong></a>
  &nbsp; · &nbsp; <a href="https://github.com/qmurzik/AnixQ/issues"><strong>Обратная связь</strong></a>
</p>

## ✦ Скачать AnixQ

| Платформа | Установка |
| :-- | :-- |
| **Android** | [AnixQ.apk](https://github.com/qmurzik/AnixQ/releases/download/android-v1.0.138/AnixQ.apk) · [Все версии](https://github.com/qmurzik/AnixQ/releases) |
| **Android TV / Google TV** | [AnixQ-TV.apk](https://github.com/qmurzik/AnixQ/releases/download/tv-v1.0.144/AnixQ-TV.apk) · [Установка через Downloader](https://qmurzik.github.io/AnixQ/tv/) |
| **iPhone / iPad (iOS 16.1+)** | [AnixQ.ipa](https://github.com/qmurzik/AnixQ/releases/download/v1.0.96/AnixQ.ipa) · GBox / AltStore / SideStore |
| **Windows x64** | [AnixQ Windows (ZIP)](https://github.com/qmurzik/AnixQ/releases/download/windows-qt-v1.1.12/AnixQ-Qt-Windows-x64.zip) |

<sub>Ссылки на проверенные опубликованные сборки на 28.12.2026. Новые версии появляются в разделе <a href="https://github.com/qmurzik/AnixQ/releases">Releases</a>.</sub>

## ✦ Что умеет AnixQ

- **Каталог и медиатека:** поиск, фильтры, расписание выхода, закладки и продолжение просмотра.
- **Плеер:** выбор озвучки и источника, жесты, субтитры, пропуск опенинга, автопереход к следующей серии.
- **Оформление:** варианты Liquid Glass, адаптация управления к телефону и ТВ, настройки интерфейса.
- **Синхронизация:** прогресс и закладки AnimeLib и Shikimori.
- **Офлайн:** загрузка серий, автоматическая загрузка новых серий по Wi-Fi на поддерживаемых платформах.
- **iOS:** поиск тайтла по кадру, PiP, AirPlay, виджеты, Live Activity, команды Siri и уведомления о сериях.

Набор возможностей и источников может зависеть от платформы, версии и доступности сервиса.

## ✦ Установка

<details>
<summary><strong>Android и Android TV</strong></summary>

Скачайте соответствующий APK и откройте файл на устройстве. На телевизоре можно использовать Downloader с адресом:

```
qmurzik.github.io/AnixQ/tv.apk
```

</details>

<details>
<summary><strong>iPhone и iPad</strong></summary>

Добавьте источник в GBox:

```
https://raw.githubusercontent.com/qmurzik/AnixQ/gbox-source/gbox.json
```

Или скачайте IPA из релизов и установите через подходящий для вашего устройства инструмент (AltStore, SideStore, Sideloadly, TrollStore). Требуется iOS 16.1 или новее.

</details>

<details>
<summary><strong>Windows</strong></summary>

Распакуйте архив Windows x64 в отдельную папку и запустите приложение. Для обновления используйте соответствующий релиз Windows.

</details>

## ✦ Разработка

<details>
<summary><strong>Сборка iOS и структура репозитория</strong></summary>

Сборки iOS выпускаются через GitHub Actions, источник GBox обновляется автоматически.

Локально на macOS:

```bash
brew install xcodegen
xcodegen generate
open AnixQ.xcodeproj
```

```
AnixQ/          приложение (SwiftUI)
AnixQWidget/    виджеты и Live Activity
AnixQShare/     расширение «Что за аниме?»
Shared/         общий код приложения и расширений
android/        Android и Android TV
site/           сайт на GitHub Pages
scripts/        генерация источника GBox
docs/           документация
```

</details>

## ✦ Обратная связь и поддержка

Если нашли ошибку, создайте [Issue](https://github.com/qmurzik/AnixQ/issues/new) и укажите платформу, версию приложения, шаги воспроизведения и скриншот или лог (без приватных данных).

[Telegram-канал qmurzik_modding](https://t.me/qmurzik_modding) · [Добровольно поддержать разработку](https://spasibomir.ru/pay/19038)

## Лицензии и источники

AnixQ не хранит и не распространяет видео. Приложение показывает содержимое сторонних сервисов; доступность определяется соответствующими сервисами.

### YummyAnime (Android / Android TV)

**Based on YummyTV — https://github.com/Helandy/YummyTV**.
Adapted extractor protocols and API mapping are licensed under **CC BY-NC 4.0**;
upstream LICENSE and NOTICE are retained in
`android/core/src/main/assets/licenses/YummyTV-LICENSE` and `YummyTV-NOTICE`.
Changes: AnixQ models, cancellable OkHttp transport, per-stream Media3 headers,
conservative matching, source identity and existing phone/TV controls.
These adapted portions are for noncommercial use under that license.

Sign in to your own YummyAnime account in Settings. AnixQ attempts to reuse or
register your own `AnixQ` application via the official API and obtain its public
`X-Application` key automatically. If the service denies automatic setup, the
Advanced section accepts your public key from https://yummyani.me/dev/applications
(or configure `YANI_APPLICATION_TOKEN` at build time). User and application
authorization are separate: unauthenticated video endpoints can return placeholders.
Tokens use Android Keystore encryption, are excluded from Gist/room messages/backups,
and are sent only to `api.yani.tv`. Phone and TV offer separate source, balancer
and voice controls, retaining the selected studio and playback position.
No third-party application or user tokens are bundled.

See [Android integration and verification](docs/yummyanime-android.md) for behavior,
source limitations and reproducible checks.


---

<p align="center"><sub>Made by qmurzik · AnixQ</sub></p>

