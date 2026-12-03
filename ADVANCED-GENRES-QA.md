# Filtros avanzados — prototipo
Base: 5582de79d8aefcc287371fe28ab455d0dd93e54c. Rama experimental, no instalar todavía.
- MangaOni: géneros originales triestado, Y/O, exclusión y búsqueda textual.
- Mangas.in: categorías recuperadas por MMRCMS si disponibles, campos manuales de respaldo, paginación textual corregida.
- TMOHentai (unoriginal): etiquetas manuales, Y/O, orden; falta verificar lista de etiquetas y variante instalada.
- Los filtros son de búsqueda, no de las pestañas Popular/Reciente. Se conservan IDs y lector originales; versión incrementada.
- Comparación de etiquetas completas sin distinguir acentos o mayúsculas; exclusión prioritaria. Metadatos ausentes no coinciden. Caché de sesión de 256 fichas, búsqueda de hasta tres páginas por petición con reintento.
- Núcleo aislado: el prototipo previo pasó 16 pruebas con modelos simulados. Este commit aún no cuenta con compilación Android ni prueba de red o dispositivo.
- CI original de Keiyoushi no publica en forks. Se requiere compilación limitada a estos módulos, firma propia persistente y generación de índice. No desinstalar extensiones antes de verificar firma, IDs y respaldo.

## Device feedback and follow-up
- User confirmed the repository, modified MangaOni installation, tri-state UI and results. Latency is high; exact tag precision still needs QA.
- MangaOni: native single inclusion shortcut; bounded persistent metadata cache (512 entries / 24 hours), populated from search and normal details. Multi-genre cold searches still need detail requests.
- TMOHentai (unoriginal): selectable tags learned from normally visited detail pages and search checks, persisted locally. Not a complete server taxonomy; text fields remain for unseen tags. Reopen catalog to refresh the menu. No new network requests merely to discover tags.
- Mangas.in: user reports Cloudflare challenge; no access-control changes. First test ordinary access in built-in WebView and compare unfiltered browsing with filtered search.
- Follow-up changes need CI compilation and on-device confirmation before marking them validated.
