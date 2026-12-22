# Module changelog

Each `## <version>` section becomes the notes of the release `module-v<version>`.

## 1.0

### English

First release of our own module, based on zygisk-detach by j-hc. It takes the place of the original and keeps your list.

- Works with ReZygisk 1.0.0, where the original keeps ReZygisk from starting and loses its hook
- The hook no longer depends on how a particular Zygisk places it
- The module reports whether the hook really works, instead of only that it was placed
- With automatic detaching on, new apps are detached within seconds instead of 15 minutes or more
- The list is replaced in one step, so a reboot or a full storage can't leave half of it, and two changes at once don't lose one

KernelSU and APatch need a separate module that provides Zygisk. There is no WebUI: use the Zygisk Detach app or the `detach` command.

### Русский

Первый выпуск собственного модуля на основе zygisk-detach от j-hc. Он ставится вместо оригинального и сохраняет ваш список.

- Работает с ReZygisk 1.0.0, где оригинальный модуль не даёт ReZygisk запуститься и теряет хук
- Хук больше не зависит от того, как его ставит конкретный Zygisk
- Модуль сообщает, что хук действительно работает, а не только что он установлен
- При включённой автоотвязке новые приложения отвязываются за секунды, а не через 15 минут и больше
- Список заменяется целиком, поэтому перезагрузка или нехватка места не оставят половину, а два одновременных изменения не потеряются

Для KernelSU и APatch нужен отдельный модуль с Zygisk. WebUI нет: используйте приложение Zygisk Detach или команду `detach`.
