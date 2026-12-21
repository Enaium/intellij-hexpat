# ImHex Patterns

IntelliJ IDEA support for the [ImHex Pattern Language](https://docs.werwolv.net/pattern-language/) (`.hexpat`, `.pat`, `.hexinc`) powered by Tree-sitter.

**Features:**
- **Syntax Highlighting** — lexical and semantic highlighting for declarations, types, functions, variables, literals, preprocessor directives, and comments
- **Include / Import Navigation** — resolve and navigate `#include` and `import` paths, including string paths, import aliases, and wildcard imports
- **Internal ImHex Libraries** — automatically discovers ImHex's bundled `includes/hex`, `includes/std`, and `includes/type` libraries (and configured search folders), so internal imports resolve without project copies
- **Cross-file Resolution** — declarations in included/imported files resolve from the current file, including transitive dependencies, using stub indexes for project files and cached PSI exports for external internal libraries
- **Navigation** — go to declaration for variables, parameters, fields, functions, structs, unions, enums, bitfields, namespaces, and enum entries
- **Rename** — rename declarations together with all their references, across included/imported files
- **Find Usages** — locate references to declarations
 - **Editing** — brace matching, comment toggling (`//` and `/* */`), keyword/symbol completion, automatic closing pairs and doc comment endings, and Complete Current Statement semicolon insertion (`Ctrl/Cmd+Shift+Enter`)
- **Formatting / Structure** — Reformat Code, Enter auto-indent and doc-comment continuation, Structure View, and folding for blocks/comments
- **Inspections / Quick Fixes** — unresolved references, missing include/import files, malformed directives, duplicate declarations, and quick fixes
- **Semantic Completion / Parameter Info** — type-aware `.`/`::` member completion, `#define` macros, and function signature help
- **Hover Documentation** — renders `/** ... */` and `/*! ... */` documentation for declarations and references, including imported internal libraries and tags such as `@param`, `@tparam`, `@return`, and `@warning`
- **Include / Import Completion** — completes project and internal-library paths for `#include`, dotted/string `import`, and wildcard import statements, including nested directories and automatic delimiters
 - **Icons** — plugin and `.hexpat`/`.pat`/`.hexinc` file icons use the ImHex logo; completion and PSI declarations use IntelliJ's built-in node icons
- **Library Settings** — extra include roots via Settings or `HEXPAT_INCLUDE_PATH`
- **Error Reporting** — syntax errors reported directly in the editor
