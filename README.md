# Duelos

Plugin de duelos 1v1 para Paper. Se reta con `/duel <jugador>`, se elige un kit en un menú y los dos jugadores pelean en una arena de un mundo vacío aparte. El inventario de survival se guarda y se devuelve al terminar, aunque alguien se desconecte o el servidor se apague. Idiomas: español e inglés.

## Funciones
- Menú de kits: clásico, arquero, netherite, hacha y escudo, sin armadura y mazo. Se configuran en `kits.yml`.
- Arenas generadas solas en el mundo `duelos_arenas`, con un tema distinto según el kit (clásica, desierto, nether, hielo y end). Puede haber varios duelos a la vez.
- Solicitud por chat con botones `[ACEPTAR]` y `[RECHAZAR]`, más el comando escrito para quien no puede hacer clic (Bedrock).
- Durante el duelo:
  - Se bloquean todos los comandos menos `/duel`.
  - No se tiran objetos y no se rompen ni ponen bloques.
  - No se puede salir de la arena y nadie de fuera puede entrar.
- Nadie muere de verdad: el golpe final termina el duelo, así que no hay tumbas, no se cae nada y no aparece la pantalla de muerte.
- Si alguien se desconecta, el duelo se cancela. El otro jugador vuelve a survival y quien se fue recupera su inventario al volver a entrar.
- Estadísticas: victorias, derrotas, empates, ratio, racha y mejor racha, y victorias por kit.
- Top por victorias, racha, ratio o partidas jugadas, con las cabezas de los jugadores.
- Modo espectador: `/duel ver` muestra los duelos en curso y `/duel ver <jugador>` entra a mirar uno. El espectador no puede salir de la arena ni usar comandos, y vuelve con su inventario al salir o al terminar el duelo.
- La vida del rival se ve en la barra de acción durante la pelea (`show-opponent-health`).
- Parties: un grupo de 2 a 10 jugadores entra junto a la arena con el kit que elige el líder y pelean todos contra todos. Quien cae pasa a espectador hasta que gana el último en pie. Sus victorias se guardan aparte del 1v1.
- Placeholders de PlaceholderAPI (opcional).


## Arenas construidas y kits desde el juego (admin)
Todo se guarda en los archivos de tu servidor: `kits.yml` y la carpeta `arenas/`. Los estilos de `arenas.yml` siguen funcionando.

**Crear una arena con un builder**
1. El builder construye la arena en cualquier mundo que no sea el de duelos.
2. `/duel arena varita`: clic izquierdo en una esquina y clic derecho en la opuesta (o `/duel arena pos1` y `pos2`).
3. `/duel arena crear <nombre>` guarda una copia de los bloques.
4. Parado en cada lugar donde debe aparecer un jugador: `/duel arena spawn <nombre>` (mínimo 2; en parties se reparten).
5. Elige la arena para un kit en `/duel admin` o con `/duel kit arena <kit> <arena>`.

El plugin pega la copia en el mundo de duelos y la encierra con barreras invisibles (`/duel arena barreras <nombre> off` para quitarlas). Si el builder cambia la construcción, `/duel arena actualizar <nombre>` vuelve a copiarla.

**Kits**
- `/duel kit crear <nombre> [arena]`: crea el kit con tu inventario, armadura y segunda mano; el icono es lo que tengas en la mano.
- `/duel kit editar <nombre>`: cofre con los ítems del kit; se guarda al cerrar.
- `/duel kit nombre`, `descripcion` (líneas separadas con `|`), `icono`, `arena`, `activar`, `desactivar`, `borrar`, `lista`.
- `/duel admin` abre un menú con todo esto.

Los kits guardados desde el juego conservan encantamientos por encima del máximo, nombres, descripciones y cualquier componente.

## Instalación
1. Copia `Duelos-1.0.0.jar` en `plugins/`.
2. Reinicia el servidor.
3. Ajusta `config.yml`, `kits.yml` y `arenas.yml` en `plugins/Duelos/` y usa `/duel reload`.

Funciona en Paper 1.18.2 o superior y se comprobó contra Paper 26.4. El kit de mazo solo se carga en 1.21 o superior; en versiones anteriores se omite.

## Comandos
| Comando | Qué hace |
|---|---|
| `/duel` | Menú principal: solicitudes, estadísticas y top |
| `/duel <jugador>` | Elegir kit y retar |
| `/duel aceptar [jugador]` · `/duel rechazar [jugador]` | Responder a una solicitud (sin nombre, la más reciente) |
| `/duel salir` | Rendirse (cuenta como derrota) o dejar de mirar un duelo |
| `/duel ver [jugador]` | Mirar un duelo en curso (alias: `spect`, `spectate`) |
| `/duel stats [jugador]` | Estadísticas |
| `/duel top [victorias\|racha\|ratio\|jugados]` | Ranking |
| `/duel reload` | Recargar la configuración (admin) |
| `/duel cancelar <jugador>` | Cancelar un duelo sin resultado (admin) |
| `/party invitar <jugador>` | Invitar a tu party; si no tienes, la crea (también `/party <jugador>`) |
| `/party aceptar [líder]` · `/party rechazar [líder]` | Responder a una invitación |
| `/party` | Ver los miembros |
| `/party duelo` | El líder elige el kit y entran todos |
| `/party salir` · `/party expulsar <jugador>` · `/party disolver` | Salir, expulsar (líder) o disolver (líder) |

Alias: `/duelo` y `/duelos`. Los subcomandos también aceptan inglés: `accept`, `deny`, `leave`, `spectate`, `cancel`. `/party` acepta `invite`, `accept`, `deny`, `duel`, `leave`, `kick` y `disband`.

### Permisos
- `duelos.use`: usar el plugin (todos, por defecto).
- `duelos.admin`: recargar, cancelar duelos, entrar al mundo de arenas y construir en él (OP).

## Placeholders
`%duelos_wins%` `%duelos_losses%` `%duelos_draws%` `%duelos_played%` `%duelos_streak%` `%duelos_best_streak%` `%duelos_ratio%` `%duelos_in_duel%` `%duelos_opponent%` `%duelos_kit%` `%duelos_party_wins%` `%duelos_party_played%` `%duelos_in_party_match%` `%duelos_party_alive%`

Top: `%duelos_top_<victorias|racha|ratio|jugados>_<1-10>_<name|value>%`, por ejemplo `%duelos_top_victorias_1_name%`.

## Configuración (`config.yml`)
| Opción | Por defecto | Qué hace |
|---|---|---|
| `language` | `es` | `es` o `en` |
| `request-timeout` | `60` | Segundos que dura una solicitud |
| `countdown` | `5` | Cuenta atrás antes de pelear |
| `max-duration` | `300` | Segundos hasta declarar empate (`0` = sin límite) |
| `allowed-commands` | `duel, duelo, duelos` | Comandos permitidos durante un duelo |
| `disconnect-counts-as-loss` | `false` | Si desconectarse cuenta como derrota |
| `broadcast-results` | `true` | Anunciar los resultados en el chat |
| `show-opponent-health` | `true` | Mostrar la vida del rival en la barra de acción |
| `party-max-size` | `10` | Máximo de jugadores por party, contando al líder |
| `party-max-duration` | `600` | Segundos hasta declarar empate en una party (`0` = sin límite) |

## Compilar
```
./gradlew build
```
El jar queda en `build/libs/`. Para compilar hace falta Java 25 (comprueba también contra Paper 26.4); el plugin funciona con Java 17 o superior.

---

## English
1v1 duel and party (free-for-all) plugin for Paper. Challenge with `/duel <player>`, pick a kit from a menu and fight in an arena in a separate void world. The survival inventory is saved and given back afterwards, even if someone disconnects or the server stops. Set `language: en` in `config.yml` for English messages. Subcommands: `accept`, `deny`, `leave`, `spectate [player]`, `stats`, `top [wins|streak|ratio|played]`, `reload`, `cancel <player>`. Parties: `/party invite <player>`, `/party accept`, `/party duel` (the leader picks the kit), `/party leave`, `/party kick <player>`, `/party disband`; last one standing wins. Permissions: `duelos.use` (everyone) and `duelos.admin` (OP). Works on Paper 1.18.2+ and was checked against Paper 26.4.
