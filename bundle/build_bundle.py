#!/usr/bin/env python3
"""Build the JH∞Infinity Fabric bundle and optionally its NoLoadingScreen client variant."""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import pathlib
import re
import shutil
import sys
import time
import urllib.request
import zipfile

EXCLUDED_JAR_SUFFIXES = ("-sources.jar", "-dev.jar", "-javadoc.jar", "-shadow.jar")
BINGO_MODRINTH_URL = "https://cdn.modrinth.com/data/mHeNceaH/versions/2tozmqV3/bingo-2.15.1%2Bmc26.3.jar"
BINGO_SHA512 = (
    "b345517cb935cb758b87602e7d9be2a5d73ca4284b9ef5d65fb60bd3ecd86d8"
    "787ee0c607f98ca750af22591dfa1d93d7439827381712805cea1cf34a89783d1"
)
PINGWHEEL_URL = "https://github.com/LukenSkyne/Minecraft-Ping-Wheel/releases/download/v1.12.2-fabric-26.3/Ping-Wheel-1.12.2-fabric-26.3.jar"
PINGWHEEL_SHA512 = (
    "7195d283a6fda15da5c9c3c09c2a687bb7ecac9fb477989d38e474c7fd8860b7"
    "2a39d0796442da9b1b9073e2527ed43395d46b2b690086b512a922df726d9e1c"
)
NLS_FILENAME = "NoLoadingScreen-1.3.2-Fabric-26.3.jar"
NLS_URL = f"https://github.com/BingKKni/NoLoadingScreen/releases/download/v1.3.2/{NLS_FILENAME}"
NLS_SHA256 = "d58fe20594a79d93cce278faebc59d07d49f4cc3945cc3b0ba5f02f996231806"


def load_no_loading_screen(cache: pathlib.Path) -> bytes:
    """Only the client bundle needs this upstream jar. Pin the exact bytes being embedded."""
    cached = cache / NLS_FILENAME
    if cached.is_file():
        data = cached.read_bytes()
    else:
        for attempt in range(3):
            try:
                with urllib.request.urlopen(NLS_URL, timeout=30) as response:
                    data = response.read()
                break
            except OSError:
                if attempt == 2:
                    raise
                time.sleep(2 ** attempt)
    if hashlib.sha256(data).hexdigest() != NLS_SHA256:
        raise ValueError(f"Invalid NoLoadingScreen SHA-256. Replace {cached} with the official jar from {NLS_URL}")
    if not cached.exists():
        cache.mkdir(parents=True, exist_ok=True)
        cached.write_bytes(data)
    return data


def parse_gradle_properties(props_path: pathlib.Path) -> dict[str, str]:
    props: dict[str, str] = {}
    if not props_path.is_file():
        return props
    for raw_line in props_path.read_text(encoding="utf-8", errors="replace").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        props[k.strip()] = v.strip()
    return props


def _version_sort_key(path: pathlib.Path) -> tuple[tuple[int, ...], float, str]:
    nums = tuple(int(n) for n in re.findall(r"\d+", path.stem))
    return (nums, path.stat().st_mtime, path.name)


def find_latest_jar(
    dirs: list[pathlib.Path],
    gradle_dir: pathlib.Path | None = None,
    prefix: str | None = None,
) -> pathlib.Path:
    if gradle_dir is not None:
        props = parse_gradle_properties(gradle_dir / "gradle.properties")
        base = props.get("archives_base_name")
        ver = props.get("mod_version")
        if base and ver:
            # An older build may coexist with the current runtime copy. Check
            # every configured directory for the project's version first.
            for directory in (gradle_dir / "build" / "libs", *dirs):
                exact = directory / f"{base}-{ver}.jar"
                if exact.is_file():
                    return exact.resolve()

    candidates: list[pathlib.Path] = []
    for d in dirs:
        if not d.is_dir():
            continue
        for p in d.glob("*.jar"):
            if p.name.endswith(EXCLUDED_JAR_SUFFIXES):
                continue
            if prefix and not p.name.lower().startswith(prefix.lower()):
                continue
            candidates.append(p)
    if not candidates:
        searched = ", ".join(str(d) for d in dirs)
        raise FileNotFoundError(f"No built jar found in: {searched}" + (f" (prefix={prefix})" if prefix else ""))
    candidates.sort(key=_version_sort_key, reverse=True)
    return candidates[0].resolve()


def read_mod_meta(data: bytes) -> dict:
    with zipfile.ZipFile(io.BytesIO(data), "r") as zf:
        return json.loads(zf.read("fabric.mod.json").decode("utf-8"))


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest().upper()


def resolve_relay_dirs(repo_root: pathlib.Path) -> list[pathlib.Path]:
    candidates = [
        repo_root.parent / "relay-survival",
        repo_root.parent.parent / "relay-survival",
    ]
    dirs: list[pathlib.Path] = []
    for root in candidates:
        dirs.append(root / "build" / "libs")
        dirs.append(root / "release")
    dirs.append(repo_root / "gameplay" / "run" / "mods")
    return dirs


def resolve_relay_project_dir(repo_root: pathlib.Path) -> pathlib.Path | None:
    for root in (repo_root.parent / "relay-survival", repo_root.parent.parent / "relay-survival"):
        if (root / "gradle.properties").is_file():
            return root
    return None


def write_bundle(
    meta: dict,
    nested_inputs: dict[str, bytes],
    licenses_path: pathlib.Path,
    datapack_zip: pathlib.Path,
    output_jar: pathlib.Path,
) -> str:
    meta = dict(meta, jars=[{"file": f"META-INF/jars/{name}"} for name in nested_inputs])
    rendered_meta = (json.dumps(meta, ensure_ascii=False, indent=2) + "\n").encode("utf-8")

    output_jar.parent.mkdir(parents=True, exist_ok=True)
    if output_jar.exists():
        output_jar.unlink()

    expected_entries: dict[str, str] = {}
    with zipfile.ZipFile(output_jar, "w", compression=zipfile.ZIP_DEFLATED) as zout:
        def write_entry(arcname: str, payload: bytes, compress_type: int = zipfile.ZIP_DEFLATED) -> None:
            arc = arcname.replace("\\", "/")
            if arc in expected_entries:
                raise ValueError(f"Duplicate ZIP entry: {arc}")
            zi = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
            zi.compress_type = compress_type
            zi.external_attr = 0o644 << 16
            zout.writestr(zi, payload)
            expected_entries[arc] = sha256_bytes(payload)

        write_entry("fabric.mod.json", rendered_meta)
        write_entry("THIRD-PARTY-LICENSES.md", licenses_path.read_bytes())

        with zipfile.ZipFile(datapack_zip, "r") as zdp:
            dp_entries = sorted(
                (i for i in zdp.infolist() if not i.is_dir() and i.filename.replace("\\", "/").startswith("data/")),
                key=lambda i: i.filename.replace("\\", "/"),
            )
            for info in dp_entries:
                write_entry(info.filename.replace("\\", "/"), zdp.read(info.filename))

        nested_hashes: dict[str, tuple[int, str, str]] = {}
        for name, data in nested_inputs.items():
            arc = f"META-INF/jars/{name}"
            # Nested jars are already compressed; store uncompressed or deflated cleanly.
            write_entry(arc, data, compress_type=zipfile.ZIP_DEFLATED)
            mod_info = read_mod_meta(data)
            nested_hashes[name] = (len(data), sha256_bytes(data), f"{mod_info.get('id')}@{mod_info.get('version')}")

    # Full integrity verification
    with zipfile.ZipFile(output_jar, "r") as zchk:
        bad = zchk.testzip()
        if bad is not None:
            raise RuntimeError(f"Corrupt ZIP entry detected after write: {bad}")
        actual_names = set(zchk.namelist())
        if actual_names != set(expected_entries):
            raise RuntimeError("Output ZIP entry set mismatch")
        parsed_meta = json.loads(zchk.read("fabric.mod.json").decode("utf-8"))
        for j in parsed_meta["jars"]:
            arc = j["file"]
            if sha256_bytes(zchk.read(arc)) != expected_entries[arc]:
                raise RuntimeError(f"Nested jar verification failed: {arc}")

    bundle_bytes = output_jar.read_bytes()
    bundle_sha = sha256_bytes(bundle_bytes)

    print(f"BUILT_BUNDLE: {output_jar} ({len(bundle_bytes)} bytes, SHA256={bundle_sha})")
    for name, (size, h, ident) in nested_hashes.items():
        print(f"  NESTED {ident:42s} {size:10d} B  {h}  {name}")
    return bundle_sha


def main(argv: list[str] | None = None) -> int:
    repo_root = pathlib.Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description="Build JH∞Infinity Jar-in-Jar bundle")
    parser.add_argument("--infinity", type=pathlib.Path, default=None)
    parser.add_argument("--gameplay", type=pathlib.Path, default=None)
    parser.add_argument("--relay", type=pathlib.Path, default=None)
    parser.add_argument("--bingo", type=pathlib.Path, default=None)
    parser.add_argument("--pingwheel", type=pathlib.Path, default=None)
    parser.add_argument("--datapack", type=pathlib.Path, default=repo_root / "gameplay" / "datapacks" / "infinity-bingo.zip")
    parser.add_argument("--output", type=pathlib.Path, default=repo_root / "bundle" / "dist" / "JH\u221eInfinity-0.1.18+mc26.3.jar")
    parser.add_argument("--ascii-copy", type=pathlib.Path, default=None)
    parser.add_argument("--client-output", type=pathlib.Path, help="Also build a client-only jar with NoLoadingScreen")
    parser.add_argument("--write-checksums", action="store_true")
    args = parser.parse_args(argv)

    infinity_jar = args.infinity or find_latest_jar([repo_root / "mod" / "build" / "libs"], repo_root / "mod", prefix="infinity-")
    gameplay_jar = args.gameplay or find_latest_jar([repo_root / "gameplay" / "build" / "libs"], repo_root / "gameplay", prefix="infinity-gameplay-")
    relay_jar = args.relay or find_latest_jar(resolve_relay_dirs(repo_root), resolve_relay_project_dir(repo_root), prefix="relay-survival-")
    bingo_jar = args.bingo or find_latest_jar([repo_root / "gameplay" / "run" / "mods"], prefix="bingo-")
    pingwheel_jar = args.pingwheel or find_latest_jar([repo_root / "bundle" / "work", repo_root / "gameplay" / "run" / "mods"], prefix="Ping-Wheel-")

    if args.client_output and args.client_output.resolve() in {
        path.resolve() for path in (args.output, args.ascii_copy) if path
    }:
        parser.error("--client-output must differ from --output and --ascii-copy")
    bundle_dir = repo_root / "bundle"
    meta = json.loads((bundle_dir / "fabric.mod.json").read_text(encoding="utf-8"))
    licenses = bundle_dir / "THIRD-PARTY-LICENSES.md"
    inputs = (infinity_jar, gameplay_jar, relay_jar, bingo_jar, pingwheel_jar)
    jars = {p.name: p.read_bytes() for p in inputs}
    if len(jars) != len(inputs):
        parser.error("Nested jars must have distinct filenames")
    if not args.datapack.is_file() or not licenses.is_file():
        parser.error("Missing datapack or THIRD-PARTY-LICENSES.md")
    nls = load_no_loading_screen(bundle_dir / "work") if args.client_output else None
    server_sha = write_bundle(meta, jars, licenses, args.datapack, args.output)
    sums = {args.output.name: server_sha}
    if args.ascii_copy and args.ascii_copy.resolve() != args.output.resolve():
        args.ascii_copy.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(args.output, args.ascii_copy)
        sums[args.ascii_copy.name] = server_sha
    if args.client_output:
        client_meta = dict(meta, environment="client", name="20w14∞ All-in-One (Client)",
                           description="客户端整合包，含 NoLoadingScreen 1.3.2，作者小布丁 (BingKKni)。"
                                       "https://github.com/BingKKni/NoLoadingScreen",
                           depends=dict(meta["depends"], minecraft="=26.3"))
        jars[NLS_FILENAME] = nls
        sums[args.client_output.name] = write_bundle(client_meta, jars, licenses, args.datapack, args.client_output)
    if args.write_checksums:
        sums.update({name: sha256_bytes(data) for name, data in jars.items()})
        lines = "".join(f"{digest}  {name}\n" for name, digest in sums.items())
        (args.output.parent / "SHA256SUMS.txt").write_text(lines, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
