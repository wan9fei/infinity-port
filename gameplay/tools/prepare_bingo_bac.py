"""Prepare private Bingo conditions for one 26.3 world. Never ship the generated files.

Run against the server installation, for example
    python gameplay/tools/prepare_bingo_bac.py --server E:\\mc-server\\server --world world27
Use --source to supply an official BACAP 1.21.1 archive instead of downloading it.
The archive is only cached under config/infinity. It is never enabled as a datapack.
See the author's usage rules at https://modrinth.com/project/VoVJ47kN
"""

import argparse
import hashlib
from http.client import HTTPException
import io
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from urllib.request import Request, urlopen
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile, ZipInfo


GOALS = Path(__file__).resolve().parents[1] / "src/main/resources/infinity/bingo_bac_goals.json"
VERSION = "YPEkY5bZ"
URL = (
    f"https://cdn.modrinth.com/data/VoVJ47kN/versions/{VERSION}/"
    "BlazeandCave%27s%20Advancements%20Pack%201.21.1.zip"
)
SHA512 = (
    "a9f3d976425b1fba20488f770d8f6ac54a1148df27f0ade8d052d00696a2c336"
    "4098e2ef0ce949163ea2e25940e0badda59fe17ac654fbe5d9533823af1a6fa5"
)
DESCRIPTION = "Infinity Bingo | Local BACAP conditions | 26.3"
PACK = "infinity-bingo-bac.zip"


def atomic_write(path: Path, contents: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as tmp:
        staging = Path(tmp.name)
    try:
        staging.write_bytes(contents)
        staging.replace(path)
    finally:
        staging.unlink(missing_ok=True)


def download() -> bytes:
    agent = "Infinity-Bingo/26.3 (BACAP setup)"
    request = Request(URL, headers={"User-Agent": agent})
    try:
        with urlopen(request, timeout=45) as response:
            return response.read(32 * 1024 * 1024)
    except (OSError, HTTPException) as error:
        # Some Windows hosts use a different TLS stack for curl and Python.
        curl = shutil.which("curl")
        if curl:
            result = subprocess.run([
                curl, "-q", "--proto", "=https", "--proto-redir", "=https",
                "--retry", "2", "--retry-all-errors", "--max-time", "45",
                "--max-filesize", "33554432", "-fsSL", "-A", agent, URL,
            ], stdout=subprocess.PIPE)
            if result.returncode == 0:
                return result.stdout
        raise ValueError(f"Download failed. Supply --source with the official ZIP from {URL}") from error


def official_archive(cache: Path, source: Path | None) -> bytes:
    if source is not None or cache.exists():
        data = (source or cache).read_bytes()
    else:
        data = download()
    if hashlib.sha512(data).hexdigest() != SHA512:
        raise ValueError(f"Expected official BACAP 1.21.1 for Minecraft 26.3 ({VERSION}). SHA-512 mismatch.")
    if not cache.exists():
        atomic_write(cache, data)
    elif source is not None and cache.read_bytes() != data:
        raise ValueError(f"Refusing to overwrite a different file at {cache}")
    return data


def goal_path(goal_id: str) -> str:
    namespace, key = goal_id.split(":", 1)
    if not re.fullmatch(r"[a-z0-9_-]+(?:/[a-z0-9_-]+)*", key):
        raise ValueError(f"Invalid goal path {key!r}")
    return {"blazeandcave": "", "minecraft": "vanilla/", "structure": "structure/"}[namespace] + key


def local_conditions(source: ZipFile, vanilla: ZipFile, goal_id: str) -> tuple[str, dict]:
    path = "data/infinity_bingo/advancement/bac/" + goal_path(goal_id) + ".json"
    # Actual entry into structure pieces, age locks, Allay handoffs and shrieks
    # are checked by server hooks. Do not grant points for darkness or an empty-hand click.
    if goal_id.startswith("structure:") or goal_id in {
            "blazeandcave:adventure/allayance", "blazeandcave:biomes/welcome_to_neverland",
            "blazeandcave:mining/shriek_forever_after"}:
        return path, {"criteria": {"event": {"trigger": "minecraft:impossible"}}}
    if goal_id.startswith("minecraft:"):
        entry = json.loads(vanilla.read("data/minecraft/advancement/" + goal_id[10:] + ".json"))
        criteria = entry["criteria"]
        required = entry.get("requirements", [[k] for k in criteria])
        if len(required) != 1 or not criteria or set(required[0]) != set(criteria):
            raise ValueError(f"Review multi-step vanilla task {goal_id}")
        return path, {"criteria": criteria, "requirements": required}
    return conditions(source, goal_id)


def conditions(source: ZipFile, goal_id: str) -> tuple[str, dict]:
    if not re.fullmatch(r"blazeandcave:[a-z0-9_-]+/[a-z0-9_-]+", goal_id):
        raise ValueError(f"Unexpected advancement ID {goal_id!r}")
    key = goal_id.split(":", 1)[1]
    entry = json.loads(source.read(f"data/blazeandcave/advancement/{key}.json"))
    # Keep only the selected server-side event conditions. The original display,
    # parent chain, reward functions, announcements and pack logic are not used.
    criteria = entry["criteria"]
    if goal_id == "blazeandcave:adventure/rekt":
        criteria["iron_golem"]["conditions"]["entity"]["predicate"]["nbt"] = "{PlayerCreated:0b}"
    elif goal_id == "blazeandcave:potion/gas":
        # The full pack tags non-dragon clouds with a tick function. In the
        # standalone pack, require a player-owned cloud on the killing blow.
        blow = criteria["kill_magic"]["conditions"]["killing_blow"]
        cloud = blow["direct_entity"]
        if (cloud["entity_type"] != "minecraft:area_effect_cloud"
                or cloud.pop("entity_tags") != {"all_of": ["aec_player_created"]}):
            raise ValueError("Unexpected lingering potion criterion")
        blow["source_entity"] = {"entity_type": "minecraft:player"}
    elif goal_id == "blazeandcave:mining/punching_bag":
        # The vanilla EntityPredicate field is 'flags', without a namespace.
        for step in criteria.values():
            target = step["conditions"]["entity"]["predicate"]
            target["flags"] = target.pop("minecraft:flags")
    required = entry.get("requirements", [[k] for k in criteria])
    if len(required) != 1 or not criteria or set(required[0]) != set(criteria):
        raise ValueError(f"{goal_id} must be a single event with optional alternatives")
    if any(step["trigger"].split(":")[-1] == "impossible" for step in criteria.values()):
        raise ValueError(f"{goal_id} requires an external grant")
    trivial = {"consume_item", "placed_block", "using_item", "used_totem", "inventory_changed",
               "default_block_use", "item_used_on_block", "enter_block", "started_riding"}
    if any(step["trigger"].split(":")[-1] in trivial for step in criteria.values()):
        raise ValueError(f"{goal_id} is a simple item or block task, not a relay challenge")
    raw = json.dumps(criteria)
    namespaces = set(re.findall(r'"#?([a-z0-9_.-]+):', raw))
    if namespaces != {"minecraft"} or any(k in raw for k in ('"scores"', '"advancements"', '"dimension"', '"entity_tags"')):
        raise ValueError(f"{goal_id} has a non-vanilla or persistent prerequisite")
    return f"data/infinity_bingo/advancement/bac/{key}.json", {
        "criteria": criteria,
        "requirements": required,
    }


def build_pack(archive: bytes, vanilla_jar: Path) -> tuple[bytes, int]:
    index = json.loads(GOALS.read_text(encoding="utf-8"))
    if index["version"] != 2 or index["sourceVersion"] != VERSION:
        raise ValueError("Goal index does not match the pinned BACAP version")
    ids = [goal["id"] for goal in index["goals"]]
    if not ids or len(ids) != len(set(ids)):
        raise ValueError("Goal index is empty or contains duplicate IDs")
    files = {"pack.mcmeta": {"pack": {
        "description": DESCRIPTION, "min_format": [121, 0], "max_format": [121, 0],
    }}}
    with ZipFile(io.BytesIO(archive)) as source, ZipFile(vanilla_jar) as vanilla:
        if json.loads(vanilla.read("version.json"))["id"] != "26.3":
            raise ValueError("Expected the Minecraft 26.3 server jar")
        expected = {n.split("/")[-1][:-5] for n in vanilla.namelist()
                    if n.startswith("data/minecraft/worldgen/structure/") and n.endswith(".json")}
        mapped = [key for item in index["goals"] for key in item.get("structures", [])]
        if set(mapped) != expected or len(set(mapped)) != len(mapped):
            raise ValueError("Incomplete or duplicate structure mapping")
        for goal in sorted(ids):
            name, data = local_conditions(source, vanilla, goal)
            if name in files:
                raise ValueError(f"Duplicate private advancement {name}")
            files[name] = data
    # Re-running the tool produces identical bytes; no timestamp churn on reload.
    output = io.BytesIO()
    with ZipFile(output, "w") as z:
        for path, data in files.items():
            z.writestr(ZipInfo(path), json.dumps(data, separators=(",", ":")), compress_type=ZIP_DEFLATED)
    return output.getvalue(), len(ids)


def current_world(server: Path) -> str:
    properties = server / "server.properties"
    for line in properties.read_text(encoding="utf-8-sig").splitlines():
        key, sep, value = line.partition("=")
        if sep and key.strip() == "level-name":
            return value.strip()
    return "world"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--server", type=Path, required=True, help="Server installation directory")
    parser.add_argument("--world", help="World folder name, default from server.properties")
    parser.add_argument("--source", type=Path, help="Official local BACAP 1.21.1 ZIP for offline setup")
    parser.add_argument("--vanilla", type=Path, help="Unbundled Minecraft 26.3 server jar")
    args = parser.parse_args()
    try:
        server = args.server.resolve(strict=True)
        if not server.is_dir():
            raise ValueError(f"Not a server directory: {server}")
        world = args.world if args.world is not None else current_world(server)
        dest = (server / world / "datapacks" / PACK).resolve()
        cache = (server / "config/infinity/bacap.zip").resolve()
        if not world or dest.parents[2] != server or not cache.is_relative_to(server):
            raise ValueError("Expected a world folder and config directory directly inside the server")
        if dest.exists():
            with ZipFile(dest) as existing:
                if json.loads(existing.read("pack.mcmeta"))["pack"]["description"] != DESCRIPTION:
                    raise ValueError(f"Refusing to overwrite an unrelated pack at {dest}")
        vanilla = args.vanilla or server / "versions" / "26.3" / "server-26.3.jar"
        data, count = build_pack(official_archive(cache, args.source), vanilla)
        if not dest.exists() or dest.read_bytes() != data:
            atomic_write(dest, data)
        print(f"Prepared {count} local Bingo advancement conditions at {dest}")
        print("Restart the server or reload datapacks before starting Bingo.")
        print("For this server only. Do not redistribute the cache or generated pack.")
    except (OSError, ValueError, KeyError, BadZipFile) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
