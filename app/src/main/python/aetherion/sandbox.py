"""Restricted in-process Python sandbox for Aetherion plugins.

This is a defence-in-depth policy for plugins loaded in the app's embedded Python runtime,
not OS-process isolation. It combines static AST validation (imports, builtins and attribute
access) with a runtime module/builtin allowlist so plugin code can only reach safe pure-Python
helpers and the declared host SDK actions. All side effects, network and storage still go
through the host dispatcher and its consent/scope enforcement.
"""
from __future__ import annotations

import ast
import builtins
import importlib
import types
from typing import Any, Callable, Dict, Iterable, List, Optional, Set

MAX_SOURCE_CHARS = 512_000

# Exact top-level modules a plugin may import. Submodules are listed explicitly.
ALLOWED_IMPORT_MODULES = frozenset({
    "aetherion.plugins",
    "aetherion.ui",
    "json",
    "re",
    "math",
    "time",
    "datetime",
    "hashlib",
    "hmac",
    "base64",
    "urllib.parse",
    "email.utils",
    "xml.etree.ElementTree",
    "typing",
    "collections",
    "itertools",
    "functools",
    "string",
    "unicodedata",
    "statistics",
})

# Public attributes exposed by imported modules. Anything not listed is denied at runtime
# (for example xml.etree.ElementTree.parse/iterparse perform file/network I/O, and
# string.Formatter can traverse attributes via format fields).
ALLOWED_MODULE_ATTRIBUTES: Dict[str, Set[str]] = {
    "aetherion.plugins": {"PluginLogger", "ScriptLogger"},
    "aetherion.ui": {
        "UIBuilder", "UIField", "BoolField", "IntField", "StringField", "DropdownField",
        "OAuthField", "MusicPickerField", "LocationPickerField", "GifPickerField",
        "StylePickerField", "AppPickerField",
    },
    "json": {"dumps", "loads", "JSONDecodeError", "JSONEncoder", "JSONDecoder", "detect_encoding"},
    "re": {
        "compile", "match", "search", "fullmatch", "findall", "finditer", "sub", "subn",
        "split", "escape", "IGNORECASE", "I", "MULTILINE", "M", "DOTALL", "S",
        "VERBOSE", "X", "ASCII", "A", "UNICODE", "U",
    },
    "math": {
        "acos", "acosh", "asin", "asinh", "atan", "atan2", "atanh", "ceil", "comb",
        "copysign", "cos", "cosh", "degrees", "dist", "e", "erf", "erfc", "exp",
        "expm1", "fabs", "factorial", "floor", "fmod", "frexp", "fsum", "gamma", "gcd",
        "hypot", "inf", "isclose", "isfinite", "isinf", "isnan", "isqrt", "lcm", "ldexp",
        "lgamma", "log", "log10", "log1p", "log2", "modf", "nan", "nextafter", "perm",
        "pi", "pow", "prod", "radians", "remainder", "sin", "sinh", "sqrt", "tan",
        "tanh", "tau", "trunc", "ulp",
    },
    "time": {
        "time", "time_ns", "monotonic", "monotonic_ns", "perf_counter", "sleep",
        "gmtime", "localtime", "mktime", "strftime", "strptime", "struct_time",
        "asctime", "ctime", "timezone",
    },
    "datetime": {
        "datetime", "date", "time", "timedelta", "timezone", "tzinfo", "MINYEAR",
        "MAXYEAR", "UTC",
    },
    "hashlib": {
        "md5", "sha1", "sha224", "sha256", "sha384", "sha512", "sha3_224", "sha3_256",
        "sha3_384", "sha3_512", "blake2b", "blake2s", "new", "algorithms_available",
        "algorithms_guaranteed", "pbkdf2_hmac", "scrypt",
    },
    "hmac": {"new", "compare_digest", "digest"},
    "base64": {
        "b64encode", "b64decode", "urlsafe_b64encode", "urlsafe_b64decode",
        "standard_b64encode", "standard_b64decode", "b32encode", "b32decode",
        "b16encode", "b16decode", "encodebytes", "decodebytes",
    },
    "urllib.parse": {
        "quote", "quote_plus", "unquote", "unquote_plus", "urlencode", "urlparse",
        "urlsplit", "parse_qs", "parse_qsl", "urljoin", "urldefrag", "unwrap",
    },
    "email.utils": {
        "parsedate_to_datetime", "parsedate", "formatdate", "format_datetime",
        "parseaddr", "getaddresses", "quote", "unquote", "collapse_rfc2231_value",
    },
    "xml.etree.ElementTree": {
        "fromstring", "fromstringlist", "tostring", "tostringlist", "Element",
        "SubElement", "Comment", "ProcessingInstruction", "QName", "TreeBuilder",
        "XMLParser", "XMLPullParser", "register_namespace", "ParseError",
    },
    "typing": {
        "Any", "Callable", "Dict", "Optional", "List", "Tuple", "Union", "Set",
        "FrozenSet", "Mapping", "MutableMapping", "Sequence", "MutableSequence",
        "Iterable", "Iterator", "Generator", "TypeVar", "Generic", "Literal",
        "Final", "ClassVar", "NoReturn", "Type", "cast", "overload",
    },
    "collections": {
        "deque", "defaultdict", "OrderedDict", "Counter", "ChainMap", "UserDict",
        "UserList", "UserString", "namedtuple",
    },
    "itertools": {
        "accumulate", "chain", "combinations", "combinations_with_replacement",
        "compress", "count", "cycle", "dropwhile", "filterfalse", "groupby", "islice",
        "pairwise", "permutations", "product", "repeat", "starmap", "takewhile", "tee",
        "zip_longest",
    },
    "functools": {"reduce", "partial", "lru_cache", "cache", "wraps", "cmp_to_key"},
    "string": {
        "ascii_letters", "ascii_lowercase", "ascii_uppercase", "capwords", "digits",
        "hexdigits", "octdigits", "punctuation", "printable", "whitespace",
    },
    "unicodedata": {
        "category", "combining", "decomposition", "east_asian_width", "is_normalized",
        "lookup", "mirrored", "name", "normalize", "numeric", "unidata_version",
    },
    "statistics": {
        "mean", "fmean", "geometric_mean", "harmonic_mean", "median", "median_low",
        "median_high", "median_grouped", "mode", "multimode", "quantiles", "pstdev",
        "pvariance", "stdev", "variance",
    },
}

FORBIDDEN_NAMES = frozenset({
    "eval", "exec", "compile", "open", "input", "__import__", "globals", "locals",
    "vars", "getattr", "setattr", "delattr", "breakpoint", "memoryview",
    "__builtins__", "__loader__", "__spec__", "__file__", "__cached__", "__package__",
    "__build_class__", "help", "dir", "type", "object", "super", "classmethod",
    "staticmethod", "property", "hasattr", "callable",
})

BLOCKED_ATTRIBUTES = frozenset({"format", "format_map", "with_traceback"})

SAFE_BUILTIN_NAMES = (
    "abs", "all", "any", "bool", "dict", "divmod", "enumerate", "filter", "float",
    "frozenset", "int", "isinstance", "iter", "len", "list", "map", "max", "min",
    "next", "range", "reversed", "round", "set", "slice", "sorted", "str", "sum",
    "tuple", "zip", "Exception", "ValueError", "TypeError", "KeyError", "IndexError",
    "RuntimeError", "AttributeError", "StopIteration", "NotImplementedError",
    "ZeroDivisionError", "ArithmeticError", "LookupError", "OverflowError",
)


class SandboxViolation(ValueError):
    """Raised when plugin source or runtime behaviour is outside the plugin sandbox."""


def _safe_label(filename: str) -> str:
    """Only expose a bare filename/plugin label in user-facing errors, never directories."""
    text = str(filename or "").replace("\\", "/").rsplit("/", 1)[-1].strip()
    return text or "<plugin>"


def _is_allowed_prefix(full_name: str) -> bool:
    return any(
        module == full_name or module.startswith(full_name + ".")
        for module in ALLOWED_IMPORT_MODULES
    )


class _SafeModuleProxy:
    """Module proxy exposing only allowlisted public attributes and allowed submodules."""

    __slots__ = ("_full_name",)

    def __init__(self, full_name: str):
        object.__setattr__(self, "_full_name", full_name)

    def __getattr__(self, name: str) -> Any:
        if name.startswith("_"):
            raise SandboxViolation(f"private module attribute is not allowed: {name}")
        full_name = object.__getattribute__(self, "_full_name")
        child = full_name + "." + name
        if full_name not in ALLOWED_MODULE_ATTRIBUTES and _is_allowed_prefix(child):
            return _SafeModuleProxy(child)
        if full_name in ALLOWED_IMPORT_MODULES:
            allowed = ALLOWED_MODULE_ATTRIBUTES.get(full_name, set())
            if name not in allowed:
                raise SandboxViolation(f"attribute not allowed in sandbox: {full_name}.{name}")
            try:
                value = getattr(importlib.import_module(full_name), name)
            except AttributeError as exc:
                raise SandboxViolation(
                    f"attribute not available in sandbox: {full_name}.{name}"
                ) from exc
            if isinstance(value, types.ModuleType):
                raise SandboxViolation(f"module attribute is not allowed: {full_name}.{name}")
            return value
        if _is_allowed_prefix(child):
            return _SafeModuleProxy(child)
        raise SandboxViolation(f"module attribute not allowed in sandbox: {full_name}.{name}")

    def __setattr__(self, name: str, value: Any) -> None:
        raise SandboxViolation("plugins cannot modify imported modules")

    def __repr__(self) -> str:
        return f"<sandbox module {object.__getattribute__(self, '_full_name')}>"


def restricted_import(
    name: str,
    globals: Optional[Dict[str, Any]] = None,
    locals: Optional[Dict[str, Any]] = None,
    fromlist: Iterable[str] = (),
    level: int = 0,
) -> Any:
    if level != 0:
        raise SandboxViolation("relative imports are not allowed in plugins")
    if not isinstance(name, str) or name not in ALLOWED_IMPORT_MODULES:
        raise SandboxViolation(f"import not allowed in plugin sandbox: {name}")
    if fromlist:
        return _SafeModuleProxy(name)
    if "." in name:
        top = name.split(".", 1)[0]
        if not _is_allowed_prefix(top):
            raise SandboxViolation(f"import not allowed in plugin sandbox: {name}")
        return _SafeModuleProxy(top)
    return _SafeModuleProxy(name)


def build_restricted_builtins() -> Dict[str, Any]:
    safe: Dict[str, Any] = {}
    for name in SAFE_BUILTIN_NAMES:
        if hasattr(builtins, name):
            safe[name] = getattr(builtins, name)
    safe["__import__"] = restricted_import
    return safe


def validate_ast(tree: ast.AST, filename: str = "<plugin>") -> None:
    label = _safe_label(filename)
    if not isinstance(tree, ast.Module):
        raise SandboxViolation(f"{label}: expected a Python module")
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for alias in node.names:
                if alias.name not in ALLOWED_IMPORT_MODULES:
                    raise SandboxViolation(
                        f"{label}:{getattr(node, 'lineno', '?')}: import not allowed in "
                        f"plugin sandbox: {alias.name}"
                    )
        elif isinstance(node, ast.ImportFrom):
            if node.level:
                raise SandboxViolation(
                    f"{label}:{getattr(node, 'lineno', '?')}: relative imports are not allowed"
                )
            if node.module not in ALLOWED_IMPORT_MODULES:
                raise SandboxViolation(
                    f"{label}:{getattr(node, 'lineno', '?')}: import not allowed in "
                    f"plugin sandbox: {node.module}"
                )
            for alias in node.names:
                if alias.name == "*":
                    raise SandboxViolation(
                        f"{label}:{getattr(node, 'lineno', '?')}: wildcard imports are not allowed"
                    )
        elif isinstance(node, ast.Attribute):
            if node.attr.startswith("_"):
                raise SandboxViolation(
                    f"{label}:{getattr(node, 'lineno', '?')}: private/dunder attribute "
                    f"access is not allowed: {node.attr}"
                )
            if node.attr in BLOCKED_ATTRIBUTES:
                raise SandboxViolation(
                    f"{label}:{getattr(node, 'lineno', '?')}: attribute is not allowed: {node.attr}"
                )
        elif isinstance(node, ast.Name):
            if node.id in FORBIDDEN_NAMES or node.id.startswith("__"):
                raise SandboxViolation(
                    f"{label}:{getattr(node, 'lineno', '?')}: name is not allowed in "
                    f"plugin sandbox: {node.id}"
                )
        elif isinstance(node, ast.ClassDef):
            raise SandboxViolation(
                f"{label}:{getattr(node, 'lineno', '?')}: class definitions are not allowed "
                "in plugin sandbox"
            )


def validate_source(source: str, filename: str = "<plugin>") -> ast.Module:
    label = _safe_label(filename)
    if not isinstance(source, str):
        raise SandboxViolation(f"{label}: plugin source must be text")
    if len(source) > MAX_SOURCE_CHARS:
        raise SandboxViolation(f"{label}: plugin source is too large")
    try:
        tree = ast.parse(source, filename=label)
    except SyntaxError as exc:
        raise SandboxViolation(f"{label}: syntax error: line {getattr(exc, 'lineno', '?')}") from exc
    validate_ast(tree, label)
    return tree


def validate_file(path: str) -> ast.Module:
    try:
        with open(path, encoding="utf-8") as handle:
            source = handle.read()
    except OSError as exc:
        raise SandboxViolation("cannot read plugin source") from exc
    return validate_source(source, filename=_safe_label(path))


def load_plugin_module(module_name: str, path: str) -> types.ModuleType:
    """Compile, validate and execute a plugin module in the restricted runtime."""
    label = _safe_label(path)
    try:
        with open(path, encoding="utf-8") as handle:
            source = handle.read()
    except OSError as exc:
        raise SandboxViolation("cannot read plugin source") from exc
    tree = validate_source(source, filename=label)
    code = compile(tree, label, "exec")
    module = types.ModuleType(module_name)
    module.__dict__["__name__"] = module_name
    module.__dict__["__doc__"] = None
    module.__dict__["__builtins__"] = build_restricted_builtins()
    try:
        exec(code, module.__dict__)
    except SandboxViolation:
        raise
    except Exception as exc:
        detail = str(exc).replace(path, label)
        raise RuntimeError(f"plugin load failed: {detail}") from exc
    return module
