# NE><US AI — Versión Web (GitHub Pages + Gemini API Directa)

Esta carpeta contiene la versión web completa de **NE><US AI** con diseño **Liquid Glass** (tema claro azul por defecto), barra inferior flotante y conexión directa a la API oficial de Gemini para funcionar sin errores en GitHub Pages (`https://new-platipus6767.github.io/NEXUS-AI/`).

## Cómo usar el chat en GitHub Pages
1. Entra con **Modo Dev** (o con Google si añadiste tu dominio en Firebase Auth).
2. Ve a la pestaña **Ajustes** (*Ajustes & Servidor*).
3. Pega tu **API Key de Gemini** obtenida en Google AI Studio y pulsa **Guardar Key** (se guarda en el `localStorage` de tu navegador).
4. Las peticiones se envían directamente a `https://generativelanguage.googleapis.com/v1beta/models/...:generateContent` sin depender de Firebase AI Logic ni de App Check.
