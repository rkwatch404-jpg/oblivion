# oblivion_bn: команды и права

Все права по умолчанию: OP.

| Команда | Действие | Право |
| --- | --- | --- |
| `/oblivion reload` | Перезагрузить config.yml и messages.yml | `oblivion.command.reload` |
| `/oblivion unban <ник>` | Снять death-ban и вернуть жизнь | `oblivion.command.unban` |
| `/oblivion banlist` | Показать забаненных за смерть | `oblivion.command.banlist` |
| `/oblivion toggle` | Переключить систему death-ban | `oblivion.command.toggle` |
| `/oblivion status` | Статус плагина и модулей | `oblivion.command.status` |
| `/oblivion stats [ник]` | Статистика смертей и живых игроков | `oblivion.command.stats` |
| `/immortal set <ник>` | Выдать бессмертие | `oblivion.immortal.set` |
| `/immortal remove <ник>` | Снять бессмертие | `oblivion.immortal.remove` |
| `/immortal list` | Список бессмертных | `oblivion.immortal.list` |
| `/immortal check <ник>` | Проверить бессмертие | `oblivion.immortal.check` |
| `/nick random <ник\|all> [стиль]` | Сгенерировать уникальный ник | `oblivion.nick.random` |
| `/nick set <ник> <новый_ник>` | Изменить ник вручную | `oblivion.nick.set` |
| `/nick reset <ник\|all>` | Вернуть оригинальное имя | `oblivion.nick.reset` |
| `/skin random <ник\|all>` | Случайный скин из пула | `oblivion.skin.random` |
| `/skin set <ник> <аккаунт\|пресет>` | Загрузить скин асинхронно | `oblivion.skin.set` |
| `/skin reset <ник\|all>` | Восстановить оригинальный скин | `oblivion.skin.reset` |
| `/tabspoof <1-1000> [стиль]` | Настроить фейковых игроков | `oblivion.tabspoof.set` |
| `/tabspoof set <1-1000>` | Изменить число записей | `oblivion.tabspoof.set` |
| `/tabspoof off` | Удалить все фейковые записи | `oblivion.tabspoof.off` |
| `/tabspoof refresh` | Перегенерировать записи | `oblivion.tabspoof.refresh` |
| `/fakedeath <ник> [причина]` | Фейковая смерть без бана | `oblivion.fakedeath` |
| `/fakedeath random [стиль] [число]` | Серия случайных смертей | `oblivion.fakedeath.random` |
| `/fakejoin <ник>` | Сообщение о входе | `oblivion.fakejoin` |
| `/fakeleave <ник>` | Сообщение о выходе | `oblivion.fakeleave` |
| `/fakechat <ник> <сообщение>` | Чат от имени персонажа | `oblivion.fakechat` |
| `/broadcastas <ник> <сообщение>` | Объявление от имени персонажа | `oblivion.broadcastas` |
| `/fakeadvancement <ник> <текст>` | Достижение в чате, без toast | `oblivion.fakeadvancement` |
| `/fakeban <ник>` | Сообщение о бане без отключения | `oblivion.fakeban` |
| `/fakeop <ник>` | Сообщение о выдаче OP без прав | `oblivion.fakeop` |
| `/freeze <ник\|all>` | Заморозить игроков | `oblivion.freeze` |
| `/unfreeze <ник\|all>` | Снять заморозку | `oblivion.unfreeze` |
| `/freezeall` | Заморозить всех | `oblivion.freezeall` |
| `/unfreezeall` | Разморозить всех | `oblivion.unfreezeall` |
| `/vanish` | Переключить невидимость | `oblivion.vanish` |
| `/camera` | Режим оператора; повторный вызов возвращает назад | `oblivion.camera` |
| `/title <титл> \| <субтитл>` | Титл всем игрокам | `oblivion.title` |
| `/god [ник]` | Переключить бессмертие | `oblivion.god` |
| `/fly [ник]` | Переключить полёт | `oblivion.fly` |
| `/speed <0.01-1> [ник]` | Изменить скорость полёта | `oblivion.speed` |
| `/lightning <ник>` | Визуальная молния без урона | `oblivion.lightning` |
| `/scene save <имя>` | Сохранить позиции онлайн-игроков | `oblivion.scene.save` |
| `/scene load <имя>` | Вернуть игроков на сохранённые позиции | `oblivion.scene.load` |
| `/scene list` | Список сохранённых сцен | `oblivion.scene.list` |
| `/timeset <day\|noon\|sunset\|night>` | Время во всех мирах | `oblivion.timeset` |
| `/weather <clear\|rain\|thunder>` | Погода во всех мирах | `oblivion.weather` |

Дополнительно: oblivion.bypass, oblivion.vanish.see, oblivion.*.
