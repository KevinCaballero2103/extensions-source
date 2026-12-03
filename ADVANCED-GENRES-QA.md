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

## MangaOni latency / sparse page fix (device report: ~60 seconds per batch)
- Mihon SourcePagingSource (6770b88) rejects empty lists regardless of hasNextPage; do not return empty pages with a continuation as a workaround.
- MangaOni detail metadata requests now use structured concurrency, at most three concurrent requests, preserving catalog order and exact matching. Session cache accessed only on the parent coroutine. Existing persistent cache retained.
- Sparse searches automatically scan up to 8 pages or until a 40-second soft budget between pages, and resume from the next raw page on retry. True empty final pages retain Mihon's native no-results handling. A request in progress can exceed the soft budget; no unlimited crawl or server access workaround. Other two extensions unchanged.
- Actual throughput, current site filtering capabilities and device behavior still require QA; do not claim a measured speedup.

## Native-first follow-up (Zonatmo reference)
- Zonatmo's verified source sends genres[] to its own listing API; no equivalent multi-genre endpoint verified for these three sites. Public MangaOni directory visible, parameterized pages and Mangas.in category page inaccessible to web verification.
- MangaOni: native OR union of 2–4 selected category feeds, on by default and visibly configurable; per-feed order, interleaved, not global sort. Pure inclusion requires no detail requests; with exclusions verify metadata. Other cases use existing exact filters. Deduplicate URLs and stop exhausted feeds.
- Mangas.in: use existing MMRCMS cat parameter only with known selected category IDs; verify full genres locally; retain Cloudflare protections and rate limit. Add persistent cache.
- TMOHentai: no verified native tag API; reuse locally verified metadata in persistent cache; keep progressive known-tag list and rate limit.
- All three: bounded sparse-page continuation; no claim of measured performance or live native union validation until device test.
