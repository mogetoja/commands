# AddCommand

Plugin na Paper 1.21 (Java 21) do tworzenia wlasnych komend przez GUI.

- `/addcommand` - GUI tworzenia komend i lista (Shift + klik usuwa)
- `/delcommand <nazwa>` - usuwa komende
- Stworzone komendy domyslnie widza i moga uzyc tylko OP lub gracze z `addcommand.use.<nazwa>`
- Uprawnienie: `addcommand.admin` (domyslnie OP)

W akcji komendy dzialaja: `{player}`, `{args}` (tylko tryb gracza) oraz `;` miedzy komendami.
Uwaga: komende w trybie konsoli moze uzyc kazdy, kto ma do niej dostep.

## Budowanie

    mvn package

Plik jar: `target/AddCommand-1.0.jar`.
