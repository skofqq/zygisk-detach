# Changelog

Each `## <version>` section becomes the notes of that GitHub release, and the in-app updater shows them before installing. Write them for users, newest version on top.

## 1.16

### English

- Update once: long press a detached app to let Play Store update it. It is detached again right after the update, or after an hour if there was none
- History: any change can be undone, and the list goes back to what it was before it
- Notices on Home no longer open half hidden above the top of the screen

### Русский

- «Обновить один раз»: долгое нажатие на отвязанное приложение разрешает Play Store его обновить. После обновления оно снова отвяжется, а если обновления не было, то через час
- История: любое изменение можно отменить, и список станет таким, каким был до него
- Карточки с уведомлениями на главной больше не открываются наполовину за верхним краем экрана

## 1.15

### English

- Our own zygisk-detach module, based on the one by j-hc: it works with ReZygisk 1.0.0, detaches new apps within seconds and confirms that the hook really works. The app installs and updates it with one tap; your list stays
- The hook check no longer trusts a hook that was placed but never used (with our module)
- The detach list is no longer erased when the module can't read it: the app says so and offers to restore the last list it saw
- An empty list no longer replaces the automatic backup
- Applying changes or a preset no longer undoes apps that were detached automatically while the app was open
- On KernelSU and APatch the app notices when no Zygisk module is installed and says what to install, instead of offering to restart Play Store

### Русский

- Собственный модуль zygisk-detach на основе модуля от j-hc: работает с ReZygisk 1.0.0, отвязывает новые приложения за секунды и подтверждает, что хук действительно работает. Приложение ставит и обновляет его одной кнопкой, список сохраняется
- Проверка хука больше не верит хуку, который установлен, но ни разу не сработал (с нашим модулем)
- Список отвязанных приложений больше не стирается, если модуль не смог его прочитать: приложение сообщает об этом и предлагает восстановить последний список, который видело
- Пустой список больше не заменяет автобэкап
- Применение изменений или пресета больше не отменяет автоотвязку, которая сработала, пока приложение было открыто
- На KernelSU и APatch приложение замечает, что модуль Zygisk не установлен, и подсказывает, что поставить, а не предлагает перезапустить Play Store

## 1.14

### English

- New design: a floating bar with four tabs (Home, Apps, Presets, Settings) that also switch with a swipe, large titles that shrink as you scroll, and rounded cards
- Home shows whether the module and its hook in Play Store work, how many apps are detached, how many apps from outside Play Store are not detached yet, and the latest changes
- On the Apps tab the bar grows a search field with the filters next to it, under your thumb. While you type, the tabs fold away and the search sits on the keyboard; the button that applies your changes appears beside it
- Fewer filters: All / User / System moved under the title of the app list, and a small menu next to the search keeps Not from Play, Not detached and Work profile
- Settings are grouped into cards, with two new ones: the app language, which switches in place without a flash, and the interface scale (80–120%)
- New built-in colors for when Material You colors are off

### Русский

- Новый дизайн: плавающая панель с четырьмя вкладками (Главная, Приложения, Пресеты, Настройки), которые переключаются и свайпом, крупные заголовки, сжимающиеся при прокрутке, и скруглённые карточки
- «Главная» показывает, работают ли модуль и его хук в Play Store, сколько приложений отвязано, сколько приложений не из Play Store ещё не отвязано, и последние изменения
- На вкладке «Приложения» над панелью появляется поиск, а рядом фильтры, всё под большим пальцем. При вводе вкладки сворачиваются и поиск встаёт на клавиатуру; кнопка применения изменений появляется рядом
- Меньше фильтров: «Все / Мои / Системные» теперь под заголовком списка, а в небольшом меню рядом с поиском остались «Не из Play», «Не отвязанные» и «Рабочий профиль»
- Настройки собраны в карточки, и появились две новые: язык приложения, который меняется сразу и без мерцания, и масштаб интерфейса (80–120%)
- Новые встроенные цвета, когда цвета Material You выключены

## 1.13

### English

- New update window, like Boxy's: a card in the middle of the screen with the app icon on a scalloped seal, the version you have and the new one, and Install / Later. "What's new" is folded under a link and opens in your app language first, with a switch to the other languages
- The window pops up by itself when you open the app and a new version is out. "Later" hides that version until a newer one comes; the check can be turned off in Settings → Updates ("Check at launch")
- Download and install are shown in the same window, with a wavy round progress and the downloaded size. After the app restarts it says "Update completed"; if something goes wrong, it shows what happened and offers to try again
- With liquid glass on, the window is frosted glass with a light rim over the blurred app

### Русский

- Новое окно обновления, как в Boxy: карточка посреди экрана с иконкой приложения на волнистой печати, текущая и новая версия, кнопки «Установить» и «Позже». «Что нового» спрятано под ссылкой и открывается сначала на языке приложения, другие языки переключаются
- Окно само появляется при запуске, когда вышла новая версия. «Позже» скрывает эту версию до выхода следующей; проверку можно выключить в Настройки → Обновления («Проверять при запуске»)
- Загрузка и установка идут в том же окне: круговой волнистый прогресс и загруженный размер. После перезапуска приложение пишет «Обновление завершено», а при ошибке показывает, что случилось, и предлагает повторить
- С включённым жидким стеклом окно становится матовым стеклом со светлой кромкой поверх размытого приложения

## 1.12

### English

- Liquid glass (Settings → Appearance, off by default): the bottom bar, the search button and field become milky frosted glass with a thin light rim, the page scrolling under the top bar dissolves into a soft blur, and the page behind the preset sheet is blurred. Needs Android 12 for the blur; on older versions the bars are simply translucent

### Русский

- Жидкое стекло (Настройки → Оформление, по умолчанию выключено): нижняя панель, кнопка и поле поиска становятся молочным матовым стеклом с тонкой светлой кромкой, страница под верхней панелью мягко размывается, а за листом пресета размыт фон. Размытие работает с Android 12, на более старых версиях панели просто полупрозрачные

## 1.11

### English

- Hook check: the app reads the module's log to see whether the hook really runs inside Play Store. Settings shows the result, and the main list warns when Play Store runs without the hook, with a button to restart it
- Apps that didn't come from Play Store are labelled with the store that installed them (with its icon) or "not from Play"; a new "Not from Play" filter can mark them all at once
- Optional automatic detaching: new apps installed from outside Play Store are detached on their own, with a notification. Official stores (RuStore, Galaxy Store, AppGallery, Xiaomi, F-Droid and others) are exceptions by default and can be changed on the "Stores to leave alone" page
- A warning before detaching apps that check Play Integrity or Play licensing (banks, wallets, WhatsApp, Discord, some games), as they may stop working
- Long press on an app opens it in Play Store
- A warning when another detach module is on and may overwrite the list
- Optional automatic backup: the list is saved to a folder of your choice after every change
- History: when and what was detached or attached back, and how (in the app, import, preset, automatically or outside the app)

### Русский

- Проверка хука: приложение читает лог модуля и показывает, действительно ли хук работает внутри Play Store. Результат виден в настройках, а в основном списке появляется предупреждение, если Play Store работает без хука, с кнопкой перезапуска
- У приложений, установленных не из Play Store, показан магазин, который их установил (с его иконкой), или «не из Play»; новый фильтр «Не из Play» позволяет отметить их все разом
- Автоотвязка (по желанию): новые приложения, установленные не из Play Store, отвязываются сами, с уведомлением. Официальные магазины (RuStore, Galaxy Store, AppGallery, Xiaomi, F-Droid и другие) по умолчанию в исключениях, их можно изменить на экране «Магазины-исключения»
- Предупреждение перед отвязкой приложений, которые проверяют Play Integrity или лицензию Play (банки, кошельки, WhatsApp, Discord, некоторые игры): они могут перестать работать
- Долгое нажатие на приложение открывает его в Play Store
- Предупреждение, если включён другой модуль отвязки, который может перезаписать список
- Автобэкап (по желанию): список сохраняется в выбранную папку после каждого изменения
- История: когда и что отвязали или вернули и каким способом (в приложении, импорт, пресет, автоматически или вне приложения)

## 1.10

### English

- Preset subscriptions: follow a preset list by link (a GitHub file, raw link or Gist, in the same JSON as "Export my presets"). Lists update by themselves twice a day or on demand, show when they were last updated, and can be opened, removed (with undo) or copied to your presets
- The preset sheet button now says "Detach N apps" and detaches them right away; apps that are already detached are listed at the end under their own heading
- New preset screen: a hint shows why Save is unavailable (no name or no apps), an empty state explains how to add apps, the title bar collapses as you scroll
- Springier Material 3 Expressive motion: lists, the detach button counter and buttons that change shape when pressed; a wavy progress bar while a subscription loads

### Русский

- Подписки на пресеты: список пресетов можно читать по ссылке (файл на GitHub, raw-ссылка или Gist, в том же JSON, что и «Экспорт моих пресетов»). Списки обновляются сами дважды в день или по кнопке, показывают дату последнего обновления, их можно открыть, удалить (с отменой) или скопировать в свои пресеты
- Кнопка в пресете теперь называется «Отвязать N приложений» и сразу их отвязывает, а уже отвязанные приложения показаны в конце списка под отдельным заголовком
- Экран нового пресета: подсказка, почему «Сохранить» недоступна (нет названия или приложений), пустое состояние с объяснением, как добавить приложения, заголовок сворачивается при прокрутке
- Больше пружинной анимации Material 3 Expressive: списки, счётчик на кнопке отвязки, кнопки меняют форму при нажатии; волнистый индикатор, пока загружается подписка

## 1.9.1

### English

- Smoother scrolling of the app list: app icons are loaded in the background right after the list opens, at the size they are shown, instead of one by one while you scroll
- Flipping a switch no longer redraws the whole screen, and filters and search don't go through every app again on each redraw

### Русский

- Список приложений прокручивается плавнее: иконки загружаются в фоне сразу после открытия списка и в том размере, в котором показываются, а не по одной во время прокрутки
- Переключатель больше не перерисовывает весь экран, а фильтры и поиск не перебирают все приложения заново при каждой перерисовке

## 1.9

### English

- Search button in the bottom bar: the bar turns into a search field right above the keyboard; back closes it. Search covers all apps
- Presets: ready-made lists of apps to detach, opened from the bookmarks icon
  - Patched and modded: music and video, social and messengers, Google apps, photo and tools, sport and news. Built from ReVanced and the Morphe patch bundles (morphe-patches, piko, De-Vanced)
  - By country: Russia (banks, Yandex, VK, Ozon, Avito, Wildberries) and China
  - "Patched by root modules": apps that your installed ReVanced/Morphe-style Magisk modules replace are found automatically
  - A preset only marks installed apps; nothing changes until you press ✓
  - App names are shown even for apps that are not installed
- Your own presets: create from scratch, from the detached apps or from a built-in preset; edit, delete with undo; export and import as JSON (a .txt detach list can be imported too)
- Settings redesigned: app card with version and module status, Material 3 Expressive theme picker, grouped sections, links to the module and the original app
- Fixed clipped labels in the bottom bar and settings

### Русский

- Кнопка поиска в нижнем меню: панель превращается в поле поиска прямо над клавиатурой, «назад» закрывает его. Поиск идёт по всем приложениям
- Пресеты: готовые списки приложений для отвязки, открываются по значку закладок
  - «Патчи и моды»: музыка и видео, соцсети и мессенджеры, приложения Google, фото и инструменты, спорт и новости. Собраны по ReVanced и наборам патчей Morphe (morphe-patches, piko, De-Vanced)
  - По странам: Россия (банки, Яндекс, VK, Ozon, Авито, Wildberries) и Китай
  - «Пропатчены root-модулями»: приложения, которые подменяют установленные Magisk-модули вроде ReVanced/Morphe, находятся автоматически
  - Пресет только отмечает установленные приложения, ничего не меняется, пока не нажата ✓
  - Названия приложений видны, даже если приложение не установлено
- Свои пресеты: создание с нуля, из отвязанных или из встроенного пресета, изменение, удаление с отменой, экспорт и импорт в JSON (можно импортировать и .txt-список)
- Новые настройки: карточка с версией и статусом модуля, выбор темы в стиле Material 3 Expressive, сгруппированные разделы, ссылки на модуль и оригинальное приложение
- Исправлен обрезанный текст в нижнем меню и настройках

## 1.8

- Экспорт и импорт списка отвязанных приложений в настройках: список сохраняется в текстовый файл, при импорте приложения из файла добавляются к текущему списку
- Проверка модуля zygisk-detach при запуске: приложение подскажет, если модуль не установлен, выключен, помечен на удаление, ждёт перезагрузки или вышла его новая версия, и предложит включить его, перезагрузить устройство или открыть релизы
- Перед обновлением приложение показывает, что нового в версии, включая пропущенные версии
- Для каждого pull request CI собирает отладочный APK

## 1.7

- Work profile and private space apps are listed with a badge, a label and their own filter
- "Both profiles" label for apps installed in both profiles
- Filter chips are grouped and mutually exclusive
- Predictive back gesture in settings

## 1.6.1

- The updater keeps working when the GitHub API rate limit is used up

## 1.6

- Renamed to Zygisk Detach, new split Play icon and animated splash screen
- Settings: light / dark / system theme and a Material You colors toggle
- Built-in updater: checks GitHub releases, downloads the APK and installs it through root
- One-tap Add to Obtainium
- Releases are signed with a permanent key

## 1.5

- Material 3 Expressive redesign with filters and a bottom bar
- Status bar no longer covers the search field
- Detached apps listed first; Detach button shown only for unsaved changes
- Translations: ru, uk, be, kk, de, es, it
