# Copied from Jewelcase

The files here that come from Jewelcase (`sobakah/jewelcase`), the commit they were copied
from, and how they differ. Keep the differences small; when a bug fixed here is a bug in
Jewelcase too, suggest the fix there (DESIGN.md §3.2).

| File here | Jewelcase file | Commit |
|---|---|---|
| `src/tags.rs` | `core/src/library/tags.rs` | `bccc5abd59b6` |
| `src/flac.rs` | `core/src/library/flac.rs` | `bccc5abd59b6` |

Not copied: `src/lib.rs` (the UniFFI front), `tests/` (new tests on generated media).

## Differences

### `src/tags.rs`

- **Files, not paths.** `read_tags` and `read_front_cover` take `&mut File` (Android hands out
  file descriptors for documents, never paths) and a `hint: Option<FileType>` from the
  document's name, used only when the contents don't tell the type (`read_tagged`, new).
  Every read seeks to the start first, as the same file is read up to three times.
- `read_release_comment` reads the same `File` instead of opening the path again.

### `src/flac.rs`

- `stream_length` takes `&mut File` instead of a path and seeks to the start itself.
