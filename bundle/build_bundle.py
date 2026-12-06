#!/usr/bin/env python3
"""Cross-platform Jar-in-Jar bundle builder for JH∞Infinity (infinity + gameplay + relay + bingo)."""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import pathlib
import re
import shutil
import sys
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
            exact = gradle_dir / "build" / "libs" / f"{base}-{ver}.jar"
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


def read_mod_meta(jar_path: pathlib.Path) -> dict:
    with zipfile.ZipFile(jar_path, "r") as zf:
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
    return dirs


def resolve_relay_project_dir(repo_root: pathlib.Path) -> pathlib.Path | None:
    for root in (repo_root.parent / "relay-survival", repo_root.parent.parent / "relay-survival"):
        if (root / "gradle.properties").is_file():
            return root
    return None


def build_bundle(
    repo_root: pathlib.Path,
    infinity_jar: pathlib.Path,
    gameplay_jar: pathlib.Path,
    relay_jar: pathlib.Path,
    bingo_jar: pathlib.Path,
    pingwheel_jar: pathlib.Path,
    datapack_zip: pathlib.Path,
    output_jar: pathlib.Path,
    ascii_copy: pathlib.Path | None = None,
    write_checksums: bool = False,
) -> dict[str, str]:
    bundle_dir = repo_root / "bundle"
    template_meta_path = bundle_dir / "fabric.mod.json"
    licenses_path = bundle_dir / "THIRD-PARTY-LICENSES.md"

    for required in (infinity_jar, gameplay_jar, relay_jar, bingo_jar, pingwheel_jar, datapack_zip, template_meta_path, licenses_path):
        if not required.is_file():
            raise FileNotFoundError(f"Missing required input: {required}")

    meta = json.loads(template_meta_path.read_text(encoding="utf-8"))
    nested_inputs = [infinity_jar, gameplay_jar, relay_jar, bingo_jar, pingwheel_jar]
    meta["jars"] = [{"file": f"META-INF/jars/{p.name}"} for p in nested_inputs]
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
        for jar_path in nested_inputs:
            data = jar_path.read_bytes()
            arc = f"META-INF/jars/{jar_path.name}"
            # Nested jars are already compressed; store uncompressed or deflated cleanly.
            write_entry(arc, data, compress_type=zipfile.ZIP_DEFLATED)
            mod_info = read_mod_meta(jar_path)
            nested_hashes[jar_path.name] = (len(data), sha256_bytes(data), f"{mod_info.get('id')}@{mod_info.get('version')}")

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

    if ascii_copy is not None and ascii_copy.resolve() != output_jar.resolve():
        ascii_copy.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(output_jar, ascii_copy)

    if write_checksums:
        lines = [f"{bundle_sha}  {output_jar.name}"]
        if ascii_copy is not None and ascii_copy.resolve() != output_jar.resolve():
            lines.append(f"{bundle_sha}  {ascii_copy.name}")
        for jar_path in nested_inputs:
            _, h, _ = nested_hashes[jar_path.name]
            lines.append(f"{h}  {jar_path.name}")
        (output_jar.parent / "SHA256SUMS.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")

    print(f"BUILT_BUNDLE: {output_jar} ({len(bundle_bytes)} bytes, SHA256={bundle_sha})")
    for name, (size, h, ident) in nested_hashes.items():
        print(f"  NESTED {ident:42s} {size:10d} B  {h}  {name}")
    return {"bundle_sha256": bundle_sha, "bundle_size": str(len(bundle_bytes))}


def main(argv: list[str] | None = None) -> int:
    repo_root = pathlib.Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description="Build JH∞Infinity Jar-in-Jar bundle")
    parser.add_argument("--infinity", type=pathlib.Path, default=None)
    parser.add_argument("--gameplay", type=pathlib.Path, default=None)
    parser.add_argument("--relay", type=pathlib.Path, default=None)
    parser.add_argument("--bingo", type=pathlib.Path, default=None)
    parser.add_argument("--pingwheel", type=pathlib.Path, default=None)
    parser.add_argument("--datapack", type=pathlib.Path, default=repo_root / "gameplay" / "datapacks" / "infinity-bingo.zip")
    parser.add_argument("--output", type=pathlib.Path, default=repo_root / "bundle" / "dist" / "JH\u221eInfinity-0.1.0+mc26.3.jar")
    parser.add_argument("--ascii-copy", type=pathlib.Path, default=None)
    parser.add_argument("--write-checksums", action="store_true")
    args = parser.parse_args(argv)

    infinity_jar = args.infinity or find_latest_jar([repo_root / "mod" / "build" / "libs"], repo_root / "mod", prefix="infinity-")
    gameplay_jar = args.gameplay or find_latest_jar([repo_root / "gameplay" / "build" / "libs"], repo_root / "gameplay", prefix="infinity-gameplay-")
    relay_jar = args.relay or find_latest_jar(resolve_relay_dirs(repo_root), resolve_relay_project_dir(repo_root), prefix="relay-survival-")
    bingo_jar = args.bingo or find_latest_jar([repo_root / "gameplay" / "run" / "mods"], prefix="bingo-")
    pingwheel_jar = args.pingwheel or find_latest_jar([repo_root / "bundle" / "work", repo_root / "gameplay" / "run" / "mods"], prefix="Ping-Wheel-")

    build_bundle(
        repo_root=repo_root,
        infinity_jar=infinity_jar,
        gameplay_jar=gameplay_jar,
        relay_jar=relay_jar,
        bingo_jar=bingo_jar,
        pingwheel_jar=pingwheel_jar,
        datapack_zip=args.datapack,
        output_jar=args.output,
        ascii_copy=args.ascii_copy,
        write_checksums=args.write_checksums,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
