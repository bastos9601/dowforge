# DOWFORGE

App Android nativa para guardar enlaces en Supabase. La app no carga ni muestra una lista de enlaces: el usuario ingresa un código y se abre únicamente el destino asociado dentro de un navegador integrado. Los archivos descargados desde el navegador se guardan en **Descargas/dowforge**. Al terminar una descarga APK, DOWFORGE abre automáticamente el instalador de Android; el sistema solicita confirmar la instalación. El menú también incluye una biblioteca para abrir o eliminar los APK descargados.

La app también declara soporte para Android TV, muestra un banner de TV y permite recorrer los controles principales con el control remoto. En televisores, el foco del control seleccionado se resalta con un borde celeste; el mismo indicador se aplica a enlaces y botones enfocados dentro de las páginas. Los archivos descargados se guardan en `Download/dowforge/`.

El menú incluye **Subir APK a la nube**. La subida usa una URL temporal firmada por el Worker de Cloudflare; los APK se guardan en R2 y su enlace se registra en Supabase. Consulta `cloudflare-r2/LEEME.txt` para crear el bucket y desplegar el Worker. La dirección pública del Worker aún debe sustituirse por la URL que asigne Cloudflare en `MainActivity.kt` antes de compilar una APK lista para usar esta opción.

## Configuración de Supabase

1. En el proyecto Supabase que compartiste, abre **SQL Editor** y ejecuta [`supabase/schema.sql`](supabase/schema.sql). Este script bloquea la lectura masiva de la tabla y habilita la búsqueda por código mediante `find_saved_link`.
2. La app ya tiene internamente tu URL y clave pública anon. No hace falta configurar Supabase dentro de la app.
3. Para usar Netlify como dominio corto, publica `netlify/functions/dowforge.mjs` en el repositorio del sitio Netlify `dowforge`. La función crea enlaces como `https://dowforge.netlify.app/dowforge/CODIGO` y consulta Supabase para redirigir al destino. En la configuración del sitio Netlify agrega estas variables de entorno con alcance **Functions** y vuelve a desplegar:

       SUPABASE_URL=https://klvlttfbdriohiilxsgq.supabase.co
       SUPABASE_ANON_KEY=<tu clave anon pública>

   Netlify detecta la ruta `/dowforge/:code` desde la configuración de la función. La app mostrará y copiará el enlace Netlify al guardar cada código. Si tu dominio Netlify es distinto, cambia la dirección base en `MainActivity.kt` antes de compilar. La app Android debe estar ejecutando el SQL `schema.sql` en Supabase para que la función pueda buscar los códigos.
4. Abre el proyecto en Android Studio y ejecútalo.

La clave pública anon se puede incluir en una app móvil; la app la envía en los encabezados `apikey` y `Authorization`. Nunca uses una clave secreta `sb_secret_…` ni una `service_role` en la app. El SQL permite guardar enlaces públicamente y recuperarlos con el código. Los códigos numéricos pueden adivinarse; añade autenticación o códigos aleatorios con más entropía si los enlaces no deben ser públicos.

## Compilar APK

Abre esta carpeta en Android Studio, deja que sincronice Gradle y usa **Build → Build APK(s)**. Requiere Android SDK 35 y JDK 17.
