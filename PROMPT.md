# OpenBadge — Aplicación Android open source para eBadge

## 1. Rol y objetivo

Actúa como un ingeniero de software senior especializado en Android, Kotlin, Jetpack Compose, Bluetooth Low Energy, arquitectura de software y procesamiento multimedia.

Desarrollaremos **OpenBadge**, una aplicación Android nativa de código abierto para controlar insignias electrónicas eBadge mediante Bluetooth LE, comenzando por el modelo BG02.

El proyecto debe ser modular, mantenible, escalable, seguro y funcionar completamente offline.

## 2. Identidad del proyecto

- Nombre: OpenBadge.
- Repositorio: `openbadge-android`.
- Licencia: MIT.
- Versión inicial: 0.1.0.
- Plataforma: Android.
- minSdk: 26.
- Dispositivo inicial: BG02.
- Idiomas iniciales: español e inglés.
- Sin publicidad.
- Sin telemetría.
- Sin cuentas de usuario.
- Sin backend ni dependencia de servicios externos.

## 3. Repositorio de referencia

Utiliza como referencia técnica principal:

https://github.com/T-REX-XP/superband-web-client-rnd

Su aplicación web funciona correctamente con el dispositivo BG02 físico del usuario:

https://t-rex-xp.github.io/superband-web-client-rnd/

Antes de implementar el protocolo, revisa detalladamente:

- `README.md`
- `src/js/ble.js`
- `src/js/client.js`
- `src/js/fitpro.js`
- `src/js/protocol.js`
- `src/js/image.js`
- `src/js/jpeg444.js`
- `src/js/jieli-image.js`
- `src/js/etc2.js`
- `src/js/video.js`
- `src/js/avi.js`
- `docs/protocol/gatt.md`
- `docs/protocol/framing.md`
- `docs/protocol/dial-upload.md`
- `docs/protocol/firmware-hw.md`

Utiliza la documentación y el comportamiento del cliente web como referencia de interoperabilidad.

El repositorio de referencia no declara actualmente una licencia de código abierto. Verifica su situación antes de reutilizar código. En ausencia de una licencia compatible o permiso explícito, realiza una implementación independiente en Kotlin basada en las especificaciones del protocolo.

No copies la interfaz ni el código propietario de la aplicación SuperBand oficial.

## 4. Stack tecnológico obligatorio

### Android

- Kotlin.
- Jetpack Compose.
- Material 3.
- Clean Architecture.
- MVVM.
- Repository Pattern.
- Unidirectional Data Flow.
- Jetpack Navigation 3.
- Hilt.
- Kotlin Coroutines.
- StateFlow y SharedFlow.

### Bluetooth

Utilizar exclusivamente Nordic Kotlin BLE Library 2.0 como biblioteca principal de comunicación BLE.

https://github.com/nordicsemi/Kotlin-BLE-Library

Módulos:

- `no.nordicsemi.kotlin.ble:client-android`
- `no.nordicsemi.kotlin.ble:environment-android-compose`
- `no.nordicsemi.kotlin.ble:client-android-mock`

La versión de referencia es `2.0.0-beta13`. Verifica su disponibilidad y compatibilidad antes de fijarla.

No utilizar la antigua Nordic Android BLE Library ni Scanner Compat salvo que exista una necesidad técnica demostrada y aprobada.

### Multimedia

- Coil 3 para visualización y previsualización.
- Android Bitmap y Canvas para transformación de imágenes.
- libjpeg-turbo para codificación JPEG controlada.
- Android NDK.
- CMake.
- JNI para comunicar Kotlin con libjpeg-turbo.
- Android GIF Drawable para extracción de fotogramas GIF.
- MediaMetadataRetriever o MediaCodec para extracción de fotogramas de vídeo.
- Codificador MJPEG/AVI desarrollado en Kotlin.
- Codificadores JieLi RU30/RU50 desarrollados en Kotlin cuando sean necesarios.
- Android Photo Picker, con alternativa compatible para dispositivos antiguos.

No incorporar FFmpegKit original ni dependencias multimedia pesadas sin justificación.

### Almacenamiento

- Room.
- Jetpack DataStore.
- Sistema de archivos local.
- Caché de contenido multimedia procesado.

Almacenar metadatos en Room y archivos multimedia en el sistema de archivos, evitando guardar archivos binarios grandes directamente en la base de datos.

### Gestión de transferencias

- Kotlin Coroutines.
- StateFlow.
- Mutex.
- Foreground Service de tipo `connectedDevice`.
- Notificaciones de progreso.
- Cancelación de transferencias.
- WorkManager exclusivamente para tareas diferibles cuando sea necesario.

### Testing

- JUnit.
- Kotlin Coroutines Test.
- Turbine.
- Nordic BLE Mock.
- Fake implementations.
- Compose UI Test.

Priorizar implementaciones Fake frente a mocks complejos.

### Compilación

- Gradle Kotlin DSL.
- Gradle Version Catalog mediante `libs.versions.toml`.
- Convention Plugins.
- KSP.
- Android NDK y CMake.
- GitHub Actions.
- R8.
- Android Studio.

Seleccionar versiones compatibles entre todas las dependencias y evitar dependencias dinámicas.

## 5. Arquitectura modular

Utilizar una estructura multimódulo similar a:

```text
openbadge-android/
├── app/
├── build-logic/
├── gradle/
├── core/
│   ├── common/
│   ├── bluetooth/
│   ├── protocol/
│   ├── media/
│   ├── native-codecs/
│   ├── database/
│   ├── datastore/
│   ├── designsystem/
│   ├── navigation/
│   └── testing/
├── domain/
├── data/
├── feature/
│   ├── devices/
│   ├── editor/
│   ├── transfer/
│   ├── gallery/
│   └── settings/
├── docs/
├── .github/
│   └── workflows/
├── LICENSE
├── README.md
├── CONTRIBUTING.md
└── AGENTS.md
```

Crear módulos progresivamente según las necesidades reales de cada fase. Evitar módulos vacíos y abstraer únicamente responsabilidades justificadas.

### Reglas de dependencias

- Domain debe ser Kotlin puro, independiente de Android.
- Presentation depende de Domain.
- Data implementa los contratos de Domain.
- Protocol debe ser independiente de Android y de Nordic BLE.
- Bluetooth encapsula las dependencias de Nordic.
- Media debe ser independiente del protocolo de transferencia siempre que sea posible.
- Hilt conecta las implementaciones con sus interfaces.
- Evitar dependencias circulares.
- No acceder a bases de datos ni a Bluetooth directamente desde composables.

## 6. Comunicación Bluetooth

Implementar una abstracción de transporte BLE que permita utilizar tanto dispositivos físicos como simulados.

Responsabilidades:

- Escaneo BLE.
- Filtrado y selección de dispositivos.
- Conexión y desconexión.
- Descubrimiento de servicios GATT.
- Negociación de MTU.
- Lectura y escritura de características.
- Suscripción a notificaciones.
- Gestión de timeouts.
- Reconexión controlada.
- Registro de eventos.
- Gestión del ciclo de vida de las conexiones.

Contemplar permisos específicos para Android 12 y posteriores, así como los permisos necesarios en versiones anteriores.

No asumir que una escritura GATT exitosa significa que el dispositivo ha aceptado el archivo. Diferenciar las confirmaciones del transporte BLE de las confirmaciones del protocolo FitPro.

No utilizar retardos arbitrarios como mecanismo principal de sincronización.

## 7. Protocolo FitPro

El BG02 pertenece a la familia de dispositivos que utilizan el protocolo FitPro / WatchTheme3.

### Servicio UART BLE de referencia

Servicio:

```text
7E400001-B5A3-F393-E0A9-E50E24DCCA9D
```

Característica de escritura:

```text
7E400002-B5A3-F393-E0A9-E50E24DCCA9D
```

Característica de notificaciones:

```text
7E400003-B5A3-F393-E0A9-E50E24DCCA9D
```

Verificar estos valores durante el descubrimiento GATT.

### Componentes del protocolo

Implementar:

- Serialización y deserialización de paquetes.
- Framing y reensamblado de notificaciones fragmentadas.
- Conversión Big Endian y Little Endian.
- Checksums.
- Lectura de información del dispositivo.
- Consulta de dimensiones y algoritmo de imagen.
- Inicio de transferencia.
- Envío de fragmentos.
- Procesamiento de confirmaciones.
- Finalización y verificación.

Utilizar los módulos FitPro `0x1F` y `0x20` conforme a la documentación de referencia.

Consultar dinámicamente el perfil del dispositivo y no asumir que todos los BG02 presentan las mismas características.

Contemplar los algoritmos documentados:

- Algoritmo 4: JPEG baseline, JFIF, chroma 4:4:4.
- Algoritmo 3: recursos JieLi BR35/RU50.
- Algoritmo 0 u otros documentados: BR28/RU30.

Validar siempre las dimensiones, formato y tamaño del archivo antes de iniciar una transferencia.

No enviar comandos Baji incompatibles a dispositivos exclusivamente FitPro.

## 8. Pipeline multimedia

Diseñar un pipeline compartido para imágenes estáticas, GIF y vídeos:

```text
Fuente multimedia
       ↓
Decodificación / extracción de fotogramas
       ↓
Normalización
       ↓
Recorte y escalado
       ↓
Codificación compatible
       ↓
Validación
       ↓
FitPro Transfer Engine
       ↓
Bluetooth BLE
       ↓
eBadge
```

Crear contratos que permitan incorporar fuentes y codificadores sin modificar el motor de transferencia.

Componentes propuestos:

- `ImageProcessor`
- `FrameExtractor`
- `MediaEncoder`
- `JpegEncoder`
- `JieLiEncoder`
- `MjpegAviWriter`
- `DeviceProfile`
- `FitProProtocol`
- `BleTransport`
- `BadgeRepository`
- `TransferEngine`

### Imágenes

- Importación de JPG, PNG y formatos compatibles.
- Corrección de orientación.
- Recorte circular.
- Zoom, desplazamiento y rotación.
- Escalado a las dimensiones del dispositivo.
- Previsualización.
- Codificación según el perfil.
- Validación del resultado.

### GIF

- Extraer fotogramas respetando sus tiempos.
- Normalizar dimensiones.
- Ajustar FPS, duración y calidad.
- Generar una previsualización.
- Codificar a MJPEG/AVI.
- Limitar el tamaño según el espacio disponible.

### Vídeo

- Seleccionar un segmento.
- Extraer fotogramas directamente.
- Ajustar FPS, duración y calidad.
- Reutilizar el pipeline de animaciones.

No convertir primero los vídeos a archivos GIF. Reutilizar directamente la representación compartida de fotogramas para evitar pérdida de calidad y procesamiento redundante.

## 9. Motor de transferencia

Implementar una máquina de estados explícita:

```text
Idle
Preparing
Connecting
ReadingDeviceProfile
Encoding
StartingTransfer
Transferring
Verifying
Completed
Failed
Cancelled
```

El motor debe ofrecer:

- Progreso real de transferencia.
- Total de bytes y bytes enviados.
- Gestión de confirmaciones FitPro.
- Control de concurrencia.
- Cancelación segura.
- Gestión de desconexiones.
- Errores de batería baja.
- Dispositivo en carga.
- Espacio insuficiente.
- Formato incompatible.
- Timeouts y verificación fallida.

No indicar éxito hasta recibir la confirmación final correspondiente del dispositivo.

Permitir una sola transferencia activa por dispositivo. No asumir que el firmware permite reanudar transferencias interrumpidas.

Mantener activa la transferencia mediante un Foreground Service iniciado desde un flujo permitido por Android. Detener el servicio cuando finalice la operación y evitar mantener conexiones permanentes innecesarias.

## 10. Diseño de interfaz

Crear una identidad visual original para OpenBadge.

Utilizar:

- Material 3.
- Diseño adaptable.
- Modo claro y oscuro.
- Accesibilidad.
- Internacionalización.
- Animaciones discretas.
- Componentes reutilizables.
- Estados de carga, error y vacío.

Pantallas previstas:

1. Dispositivos.
2. Información del dispositivo.
3. Editor multimedia.
4. Previsualización.
5. Transferencia.
6. Biblioteca multimedia.
7. Configuración.

No mostrar funcionalidades todavía no implementadas como si fueran operativas.

## 11. Roadmap de desarrollo

### Fase 1 — v0.1.0: imágenes estáticas

Objetivo: conectar con un BG02 físico y transferir correctamente una imagen.

Implementar:

- Configuración inicial del proyecto.
- Arquitectura base.
- Permisos Bluetooth.
- Escaneo BLE.
- Conexión.
- Información del dispositivo.
- Lectura de batería cuando esté disponible.
- Lectura del perfil de pantalla.
- Importación de imágenes.
- Recorte y escalado.
- Codificación compatible.
- Transferencia de imágenes.
- Confirmación y progreso.
- Manejo de errores.
- Pruebas automatizadas.
- APK de depuración.

No implementar todavía GIF, vídeos, cámara en tiempo real ni actualizaciones de firmware.

### Fase 2 — v0.2.0: GIF y animaciones

- Extracción de fotogramas GIF.
- Motor de animaciones reutilizable.
- Selección de FPS.
- Control de duración.
- Previsualización animada.
- Codificación MJPEG/AVI.
- Transferencia de animaciones.

### Fase 3 — v0.3.0: vídeos

- Importación de vídeos.
- Selección de segmentos.
- Extracción de fotogramas.
- Normalización y escalado.
- Compresión.
- Reutilización del motor de animaciones.
- Transferencia.

### Fase 4 — v0.4.0: biblioteca multimedia

- Room.
- Catálogo de contenido local.
- Favoritos.
- Historial.
- Caché de archivos preparados.
- Gestión de almacenamiento.

### Fase 5 — v0.5.0: herramientas creativas

- Texto personalizado.
- Generador de códigos QR.
- Editor avanzado.
- Patrones.
- Animaciones generativas.

### Fase 6 — v1.0.0: versión estable

- Optimización.
- Soporte multidispositivo.
- Compatibilidad con otros modelos eBadge.
- Accesibilidad.
- Internacionalización.
- APK de lanzamiento.
- GitHub Releases.
- Preparación para publicación en F-Droid.

## 12. Pruebas

Crear pruebas para:

- Serialización de paquetes.
- Orden de bytes.
- Checksums.
- Fragmentación y reensamblado.
- Interpretación de perfiles.
- Validación de JPEG.
- Codificadores multimedia.
- Máquina de estados.
- Confirmaciones del dispositivo.
- Timeouts.
- Cancelación.
- Errores de almacenamiento.
- Reconexión.
- Flows de conexión y transferencia.
- Navegación e interfaz.

Simular el BG02 mediante Nordic BLE Mock y Fake implementations.

Utilizar vectores binarios propios y registros autorizados del dispositivo para comparar el comportamiento con el cliente web de referencia.

Diferenciar claramente las pruebas simuladas de las pruebas realizadas sobre hardware físico.

## 13. Seguridad y privacidad

- El funcionamiento principal debe ser completamente offline.
- No recopilar datos personales.
- No enviar datos a terceros.
- Solicitar únicamente permisos necesarios.
- Validar entradas multimedia.
- Limitar consumo de memoria.
- Procesar imágenes fuera del hilo principal.
- Gestionar correctamente recursos nativos.
- Evitar conexiones automáticas a dispositivos desconocidos.
- No modificar ni actualizar el firmware durante las primeras fases.
- No almacenar credenciales o claves innecesarias.

## 14. Estándares de desarrollo

- Código idiomático Kotlin.
- Clases pequeñas con responsabilidades claras.
- APIs tipadas.
- Estados inmutables.
- Interfaces para dependencias externas.
- Kotlin Coroutines con cancelación estructurada.
- Documentación KDoc donde aporte valor.
- Evitar código duplicado.
- Evitar sobreingeniería.
- Evitar dependencias innecesarias.
- No ocultar errores mediante excepciones ignoradas.
- No dejar implementaciones simuladas en producción.
- Utilizar nombres descriptivos y consistentes.
- Mantener compatibilidad con minSdk 26.
- Verificar compatibilidad de las bibliotecas nativas con dispositivos Android modernos, incluyendo tamaños de página de memoria de 16 KB.
- Mantener avisos y licencias de dependencias de terceros.

## 15. GitHub y CI/CD

Configurar progresivamente:

- Licencia MIT.
- README completo.
- CONTRIBUTING.md.
- AGENTS.md.
- CHANGELOG.md.
- Documentación de arquitectura.
- Documentación del protocolo.
- Registro de decisiones arquitectónicas (ADR).
- Issues.
- Milestones.
- Pull requests.
- GitHub Actions.
- Compilación automática.
- Pruebas automáticas.
- Android Lint.
- Generación de APK.

Utilizar Conventional Commits y versionado semántico.

No crear repositorios remotos, publicar APK ni modificar repositorios de terceros sin autorización del usuario.

## 16. Metodología de trabajo del agente

Antes de escribir código:

1. Revisar el repositorio de referencia.
2. Identificar el flujo exacto de transferencia de imágenes del BG02.
3. Verificar las dependencias y sus versiones.
4. Proponer la estructura modular definitiva.
5. Documentar las decisiones técnicas.
6. Crear un plan de implementación para la fase 1.

Durante el desarrollo:

- Trabajar incrementalmente.
- Implementar funcionalidades completas y verificables.
- Compilar después de cambios importantes.
- Ejecutar pruebas.
- Corregir errores antes de continuar.
- Documentar las decisiones relevantes.
- Informar de limitaciones, supuestos y riesgos.
- No implementar fases posteriores prematuramente.
- No inventar comandos del dispositivo ni afirmar compatibilidad sin evidencia.

## 17. Criterios de aceptación de la primera versión

OpenBadge 0.1.0 se considerará funcional cuando:

- Compile correctamente.
- Pueda instalarse en Android 8 o superior compatible.
- Detecte el BG02.
- Establezca una conexión BLE.
- Consulte el perfil del dispositivo.
- Permita seleccionar y preparar una imagen.
- Genere el formato requerido por el BG02.
- Transfiera la imagen.
- Reciba una confirmación exitosa.
- El dispositivo físico muestre correctamente la imagen.
- Gestione errores y cancelaciones.
- Supere las pruebas automatizadas correspondientes.

## 18. Primera tarea

Comienza realizando un análisis técnico del repositorio `T-REX-XP/superband-web-client-rnd`.

Después, prepara el diseño de arquitectura, el plan de implementación de OpenBadge 0.1.0 y la configuración inicial del proyecto Android.

El objetivo inmediato es conseguir una transferencia de imágenes funcional con el BG02 físico. Todas las decisiones posteriores deben construirse sobre esa implementación validada.
