# oblivion_bn 1.0.0

Исходный проект для Paper 1.21.11, Java 21.
ВАЖНО: этот экспорт не был скомпилирован или запущен в среде Studio. Готовый JAR не прилагается. Веб-интерфейс не подключён к серверу. Перед использованием обязательна проверка на тестовом сервере.

## Сборка
1. Установить JDK 21 и Gradle 8.14+.
2. Проверить java -version и gradle --version.
3. Из каталога с build.gradle.kts выполнить: gradle clean build
4. Результат при успешной сборке: build/libs/oblivion_bn.jar
Gradle Wrapper не включён: используйте установленный Gradle. Java API и зависимости не включаются внутрь JAR. Доступ к Maven-репозиториям обязателен.

## Установка
1. Сделать резервную копию мира и плагинов.
2. Установить Paper 1.21.11 и PacketEvents 2.11.2 (Spigot), не прокси-сборку.
3. Поместить oblivion_bn.jar в plugins/. Не устанавливать одновременно другой плагин с теми же командами.
4. Опционально установить PlaceholderAPI 2.11.6+.
5. Полностью перезапустить сервер. Не использовать серверный /reload.
6. Проверить /oblivion status. После редактирования файлов: /oblivion reload.

PacketEvents: https://github.com/retrooper/packetevents/releases/tag/v2.11.2
Paper: https://papermc.io/downloads/paper
PlaceholderAPI: https://www.spigotmc.org/resources/placeholderapi.6245/

## Архитектура
OblivionPlugin: жизненный цикл и зависимости.
storage/Store: YAML, неизменяемые снимки для async-login, атомарная фоновая запись.
text/Messages: Adventure, MiniMessage, отдельный legacy-режим.
identity/Names: генерация ников.
identity/ProfileService: исходные профили, ники, текстуры.
identity/SkinService: Mojang HTTP, rate limit, диск-кэш и защита от устаревших ответов.
network/PacketService: фейковые профили, батчи, визуальный hardcore, фильтр death-screen.
hardcore/LifeService: бессмертие, death-ban, звук, эффекты, журнал, webhook.
cinema/CinemaService: freeze, vanish, оператор, сцены.
command/Commands: права и дополнение команд.
integration/OblivionExpansion: необязательный PlaceholderAPI.

## Хранение
plugins/oblivion_bn/config.yml: настройки.
messages.yml: сообщения. data.yml: состояния и death-ban по UUID.
skin-cache.yml: textures value/signature и время кэширования.
deaths.log: журнал реальных смертей. admin-actions.log: административные команды.
Локальные профили Studio не переносятся в data.yml, поскольку браузер не знает подтверждённых сервером UUID игроков.

## Ограничения
- Исходники требуют реальной компиляции и серверных тестов; отсутствие ошибок не гарантируется.
- Фейковые записи не являются игроками; ванильный таб обычно ограничен 80 видимыми строками. Счётчик MOTD изменяется отдельно, не серверные слоты.
- Визуальные hardcore-сердца применяются пакетом JOIN_GAME при подключении. Это не изменение флага hardcore в level.dat.
- setPlayerProfile документирован Paper как повторная регистрация для зрителей. Скин собственного клиента может требовать повторного входа; небезопасный dimension-swap не используется.
- Собственные команды принимают ник, исходное имя или UUID. Произвольные команды других плагинов и вложенные ванильные селекторы не переписываются.
- Nickname не изменяет аутентифицированный UUID. Подписи textures не генерируются: необходимы реальные Mojang value/signature.
- MiniMessage и legacy & выбираются отдельно для каждой строки. Смешанный синтаксис не поддерживается.
- Fake advancement: чат, не toast и не настоящее достижение. Скрытие HUD и плавная интерполяция камеры находятся на стороне клиента.
- PlayerDeathEvent отменяется Paper API для бессмертия, включая /kill. В режимах INVULNERABLE/CANCEL_DEATH бан не ставится. BAN_ONLY разрешает настоящую смерть.
- Смерть передаётся стандартному механизму Paper, kick откладывается минимум на 1 тик. Фильтр combat-death пакета предназначен для предотвращения death-screen. Другие плагины, изменение приоритетов и клиентские моды могут повлиять на результат: см. TESTING.md.
- Бан хранится в собственной UUID-системе и проверяется AsyncPlayerPreLoginEvent. Внешний /pardon не очищает data.yml: используйте /oblivion unban.
- OP по умолчанию имеет oblivion.bypass и не банится. Для теста отключите право.

## Документация API
Paper API 1.21.11: https://jd.papermc.io/paper/1.21.11/
Настройка Gradle-проекта: https://docs.papermc.io/paper/dev/project-setup/
Обновление PlayerProfile: https://jd.papermc.io/paper/1.21.11/org/bukkit/entity/Player.html#setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile)
PacketEvents 2.11.2: https://github.com/retrooper/packetevents/releases/tag/v2.11.2
PlayerInfoUpdate: https://github.com/retrooper/packetevents/blob/v2.11.2/api/src/main/java/com/github/retrooper/packetevents/wrapper/play/server/WrapperPlayServerPlayerInfoUpdate.java
Adventure и MiniMessage: https://docs.advntr.dev/faq.html
Unstable SMP: https://modrinth.com/plugin/unstablesmp-scripted-plugin
Scripted SMP Utils: https://modrinth.com/project/VV5Z3bqx
Mojang API: https://minecraft.wiki/w/Mojang_API

Полный список команд: COMMANDS.md. План испытаний: TESTING.md.

## Структура проекта

```text
oblivion_bn/
|-- build.gradle.kts
|-- settings.gradle.kts
|-- README.md
|-- COMMANDS.md
|-- TESTING.md
|-- .github/
|   +-- workflows/
|       +-- build.yml
+-- src/
    +-- main/
        |-- resources/
        |   |-- plugin.yml
        |   |-- config.yml
        |   +-- messages.yml
        +-- java/
            +-- dev/
                +-- oblivion/
                    +-- bn/
                        |-- OblivionPlugin.java
                        |-- storage/
                        |   +-- Store.java
                        |-- text/
                        |   +-- Messages.java
                        |-- identity/
                        |   |-- Names.java
                        |   |-- ProfileService.java
                        |   +-- SkinService.java
                        |-- network/
                        |   +-- PacketService.java
                        |-- hardcore/
                        |   +-- LifeService.java
                        |-- cinema/
                        |   +-- CinemaService.java
                        |-- integration/
                        |   +-- OblivionExpansion.java
                        +-- command/
                            +-- Commands.java
```
