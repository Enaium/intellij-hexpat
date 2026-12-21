# ImHex Patterns — IntelliJ Plugin

IntelliJ plugin for the [ImHex Pattern Language](https://docs.werwolv.net/pattern-language/) (`.hexpat`, `.pat`, `.hexinc`).

## Features

- **Highlighting** — syntax and semantic highlighting for declarations, types, functions, fields, variables, namespaces, attributes, macros, and ImHex's built-in types
- **Navigation and refactoring** — go to declaration, find usages, and rename across included/imported files
- **Include / import** — resolve `#include` and all `import` forms, including ImHex's bundled `hex`, `std`, and `type` libraries; complete paths for project and internal-library files
- **Completion** — keywords, symbols, `#define` macros, and type-aware members after `.` and `::`
- **Editing** — brace matching, comment toggling, auto-closing pairs and doc comments, Enter indentation, Complete Current Statement (`Ctrl/Cmd+Shift+Enter`), and code formatting
- **Parameter info and hover docs** — function signature help and documentation from `/** ... */` and `/*! ... */` comments, including cross-file declarations
- **Inspections and quick fixes** — unresolved references, missing include/import files, malformed directives, and duplicate declarations
- **Structure and folding** — Structure View outline and folding for blocks, attributes, and comments
- **Icons** — ImHex logo for the plugin and pattern files, with IntelliJ node icons in completion and PSI views

## Requirements

- IntelliJ Platform 2023.1 or newer
- ImHex installation or configured include/library roots (optional; enables navigation for the built-in `hex`, `std`, and `type` libraries)

## Usage

Open any `.hexpat`, `.pat`, or `.hexinc` file. The language is registered automatically.

## Limitations

- Include/import files are searched relative to the current file, project content roots, common include directories, and detected ImHex libraries.
- `#define` macros are supported for highlighting, completion, and references; conditional directives such as `#ifdef` are not evaluated.
- Member access uses lightweight declared-type inference with a field-name fallback; there is no full expression type checker.
