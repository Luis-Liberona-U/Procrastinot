# Procrastinot

Procrastinot es una aplicación Android para organizar tareas y registrar su realización mediante fotografías de antes y después y el tiempo empleado.

Combina SQLite para la persistencia local con Firebase Authentication, Realtime Database y Storage para la autenticación y el almacenamiento en la nube.

## Ficha del proyecto

- **Nombre:** Procrastinot.
- **Asignatura:** Programación Android (IEI-093).
- **Plataforma:** Android 10 (API 29) o superior.
- **Lenguaje:** Java.
- **Persistencia local:** SQLite.
- **Servicios remotos:** Firebase Authentication, Realtime Database y Storage.
- **Estado:** En desarrollo.

## Funcionalidades implementadas

- Registro e inicio de sesión mediante Firebase Authentication.
- Sesión persistente y cierre de sesión.
- Asociación de cada cuenta de Firebase con un perfil local en SQLite.
- Pantalla principal con el nombre del usuario y su próxima tarea activa.
- Creación y edición de tareas con:
  - Nombre.
  - Descripción opcional.
  - Hora de inicio.
  - Duración estimada.
  - Repetición: una vez, diariamente, lunes a viernes o días personalizados.
- Listado de tareas del usuario conectado.
- Eliminación lógica para conservar los registros históricos.
- Sincronización de creación, edición y eliminación de tareas con Realtime Database.
- Recepción de cambios mediante `ValueEventListener` desde Mis tareas.
- Reenvío de cambios pendientes de tareas al abrir Mis tareas.
- Recordatorios locales para tareas únicas y recurrentes.
- Actualización del recordatorio al editar el horario o la repetición.
- Captura obligatoria de una fotografía inicial y otra final.
- Contador del tiempo transcurrido durante la realización.
- Pantalla de resultados con ambas fotografías locales y el tiempo empleado.
- Historial local de realizaciones completadas.
- Subida asíncrona de ambas fotografías a Firebase Storage.
- Almacenamiento de los datos del resultado y las URL HTTPS en Realtime Database.
- Protección mediante `FLAG_SECURE` en inicio de sesión y registro.

## Flujo de uso

1. Crear una cuenta e iniciar sesión.
2. Crear una tarea indicando su horario y repetición.
3. Consultar la próxima tarea desde Principal o las tareas desde Mis tareas.
4. Pulsar Comenzar tarea o acceder desde el recordatorio.
5. Tomar y confirmar la fotografía inicial para registrar el inicio.
6. Realizar la actividad y pulsar Finalizar tarea.
7. Tomar y confirmar la fotografía final.
8. Consultar el resultado y acceder posteriormente desde Historial.

La duración se calcula entre la confirmación del inicio y la pulsación de Finalizar tarea. El tiempo utilizado para tomar la fotografía final y subir los archivos no se incluye.

## Tecnologías utilizadas

- Java y Android SDK.
- Android Studio y Gradle Kotlin DSL.
- XML y ConstraintLayout.
- Material Components.
- RecyclerView, Adapter y ViewHolder.
- SQLite, SQLiteOpenHelper, ContentValues y Cursor.
- Firebase Authentication.
- Firebase Realtime Database.
- Firebase Storage.
- FileProvider y Activity Result API.
- AlarmManager, PendingIntent y BroadcastReceiver.
- ExecutorService, Handler y tareas asíncronas de Firebase.

## Organización del proyecto

- `views`: Activities y acciones de las pantallas.
- `models`: usuarios, tareas y registros de realización.
- `repositories`: operaciones locales y comunicación con Firebase.
- `database`: contrato y administrador de SQLite.
- `adapters`: presentación de datos en RecyclerView.
- `security`: gestión de la referencia a la sesión local.
- `notifications`: programación de recordatorios y publicación de avisos.
- `res/layout`: diseños de pantallas y filas de listas.
- `docs`: diagramas, capturas y documentación complementaria.

## Persistencia local

La aplicación utiliza una base de datos llamada `procrastinot.db`.

| Tabla | Propósito |
|---|---|
| `usuarios` | Guardar el perfil local y su UID de Firebase Authentication. |
| `tareas` | Guardar la configuración, propietario, identificador remoto y estado de sincronización. |
| `tarea_dias` | Guardar los días de repetición semanal. |
| `registro_tarea` | Guardar realizaciones, tiempos, rutas locales, identificador remoto y URL de fotografías. |

`ProcrastinotContract` centraliza los nombres de tablas y columnas.

`ProcrastinotDbHelper` crea y actualiza el esquema. La versión actual es la **6**.

Las tareas se relacionan con sus propietarios mediante IDs locales. El UID de Firebase identifica la cuenta remota y `firebase_id` permite asociar los registros locales con sus nodos remotos.

Las operaciones de SQLite se ejecutan fuera del hilo principal.

La eliminación de tareas es lógica: se establece `eliminada = 1` y `activa = 0`, conservando sus realizaciones históricas.

## Autenticación y sesión

Firebase Authentication gestiona el registro y la verificación de correo y contraseña. El flujo actual no utiliza Argon2 para autenticar cuentas.

Después de autenticarse, la aplicación crea o recupera el perfil local asociado al UID de Firebase.

Firebase mantiene su sesión de autenticación. `SesionManager` guarda el ID local del usuario en `SharedPreferences`, sin almacenar la contraseña.

Al abrir la aplicación, Bienvenida consulta la sesión de Firebase y prepara el perfil local antes de abrir Principal.

Cerrar sesión finaliza la sesión de Firebase y elimina la referencia local guardada. Los datos locales permanecen en SQLite.

Las cuentas antiguas que solo existían en SQLite no se migran automáticamente a Firebase Authentication.

## Sincronización de tareas

Las tareas se almacenan bajo la cuenta propietaria:

```text
usuarios/{uid}/tareas/{firebaseId}
```

Los identificadores remotos se generan mediante `push().getKey()` y se guardan en SQLite para reutilizarlos en actualizaciones.

La marca `sync_pendiente` identifica los cambios locales que todavía necesitan confirmación. Una confirmación de envío no elimina esa marca si los datos locales cambiaron durante la operación.

Mis tareas utiliza `ValueEventListener` para recibir cambios y actualizar SQLite y la lista. La escucha se retira al salir de la pantalla.

Las tareas recibidas actualizan la fila local existente sin reemplazar su ID ni borrar el historial. Las tareas con cambios locales pendientes no se sobrescriben.

Al abrir Mis tareas se solicita el reenvío de cambios pendientes, incluyendo eliminaciones lógicas. La sincronización no se ejecuta mediante un servicio permanente en segundo plano.

## Fotografías y resultados

Las fotografías se guardan inicialmente como archivos JPG en la carpeta Pictures específica de la aplicación.

SQLite conserva sus rutas en `foto_antes` y `foto_despues`. FileProvider comparte temporalmente la URI de destino con la aplicación de cámara.

Después de confirmar el guardado remoto, se almacenan las URL en SQLite y se marca el resultado como sincronizado.

Las rutas locales se conservan. Las pantallas de resultados e historial muestran las fotografías locales; la descarga de fotografías y la recuperación del historial desde otro dispositivo no están implementadas.

Si falla la subida, el resultado permanece localmente pendiente. Todavía no existe un reintento automático propio para las fotografías o resultados.

## Recordatorios y permisos

- **CAMERA:** se solicita antes de capturar fotografías.
- **POST_NOTIFICATIONS:** se solicita en Android 13 o superior desde Crear tarea.
- **SCHEDULE_EXACT_ALARM:** permite programar alarmas exactas cuando el usuario concede el acceso especial.
- **INTERNET:** permite utilizar los servicios de Firebase.

Con acceso a alarmas exactas, los recordatorios utilizan `setAlarmClock()`. En caso contrario, se utiliza una alarma aproximada que puede llegar con retraso.

Al tocar el aviso se abre la pantalla para comenzar la tarea. El receptor comprueba la sesión y la configuración de la tarea antes de publicar la notificación.

La edición local reemplaza el recordatorio con el horario y la repetición actualizados.

El almacenamiento en la carpeta específica de la aplicación no requiere permisos generales de almacenamiento.

## Seguridad

- Consultas SQLite parametrizadas y uso de `ContentValues`.
- Componentes privados con `android:exported="false"`.
- FileProvider con URI `content://` y permisos temporales.
- `FLAG_SECURE` en inicio de sesión y registro.
- Autenticación gestionada mediante Firebase Authentication.
- Reglas de Realtime Database que restringen el acceso por UID.
- Reglas de Storage que restringen el acceso por UID y validan el nombre, tamaño y tipo declarado de los archivos.

Las URL de descarga de Storage contienen un token de acceso y no deben publicarse ni compartirse.

## Capturas de pantalla

Las capturas de las pantallas principales deben incorporarse en `docs` y enlazarse desde esta sección.

## Diagramas

Los diagramas se encuentran en la carpeta [docs](docs/):

- Diagrama de navegación o UI Flow.
- Modelo entidad-relación de SQLite.

## Documentación del código

El código incluye comentarios JavaDoc para las responsabilidades de las clases y los métodos principales.

Se documentan los parámetros con `@param`, los valores devueltos con `@return` y las excepciones que pueden propagarse con `@throws`, cuando corresponde.

## Cómo ejecutar el proyecto

1. Clonar o descargar el repositorio.
2. Abrirlo en Android Studio.
3. Configurar un proyecto Firebase y registrar la aplicación Android con el identificador `com.example.procrastinot`.
4. Colocar el archivo `google-services.json` del proyecto en el módulo `app`.
5. Habilitar el proveedor Correo electrónico/Contraseña en Firebase Authentication.
6. Crear Realtime Database y publicar las reglas de acceso por usuario.
7. Habilitar Firebase Storage, crear el bucket y publicar sus reglas de seguridad. El servicio requiere un proyecto con facturación Blaze habilitada.
8. Sincronizar Gradle.
9. Conectar un teléfono o iniciar un emulador con Android 10 (API 29) o superior.
10. Ejecutar la aplicación y registrar una cuenta.

Si se utiliza el proyecto Firebase ya configurado, comprobar que los servicios y las reglas estén disponibles.

SQLite se crea automáticamente durante la primera apertura. Para probar las fotografías se recomienda un teléfono físico con cámara.

## Pruebas básicas

- Registrar una cuenta, iniciar sesión y rechazar credenciales inválidas.
- Cerrar y abrir la aplicación para comprobar la sesión persistente.
- Cerrar sesión e ingresar con otra cuenta para verificar la separación de datos.
- Crear, editar y eliminar lógicamente tareas.
- Comprobar los cambios de tareas en Realtime Database.
- Modificar una tarea desde Firebase y comprobar la actualización en Mis tareas.
- Editar una tarea sin internet y verificar su envío al recuperar conexión y abrir Mis tareas.
- Comprobar la recepción de tareas en otro dispositivo con la misma cuenta.
- Verificar los recordatorios de tareas únicas y recurrentes.
- Cambiar el horario de una tarea y comprobar que el aviso llegue a la nueva hora.
- Probar la aceptación y el rechazo de permisos.
- Completar una realización con ambas fotografías.
- Verificar las fotos en Storage y las URL del resultado en Realtime Database y SQLite.
- Comprobar que el tiempo empleado no incluya la fotografía final ni la subida.
- Eliminar una tarea con realizaciones y comprobar que su historial local se conserve.
- Comprobar `FLAG_SECURE` en inicio de sesión y registro.

