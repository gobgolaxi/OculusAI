"""Verify one assembled plugin against its bundled assets and build stamp."""
from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
from zipfile import BadZipFile, ZipFile

PLUGIN = Path(__file__).resolve().parents[1]
FLAVOURS = ("26.2", "1.21.11", "1.21.4", "1.16.5")


def properties(lines):
    return dict(line.split("=", 1) for line in lines.splitlines()
                if line.strip() and not line.startswith("#") and "=" in line)


def verify(jar, version, flavour, resource_pack, packetapi_sha256):
    try:
        with ZipFile(jar) as archive:
            damaged = archive.testzip()
            if damaged:
                raise ValueError(f"{jar}: damaged entry: {damaged}")
            required = ("build.properties", "plugin.yml", "libs/OculusPacketAPI.jar", "pack/OculusAI-pack.zip")
            for name in required:
                if archive.namelist().count(name) != 1:
                    raise ValueError(f"{jar}: expected exactly one {name}")

            stamp = properties(archive.read("build.properties").decode("utf-8"))
            if stamp.get("version") != version or stamp.get("flavour") != flavour:
                raise ValueError(f"{jar}: incorrect version or flavour stamp")
            metadata = archive.read("plugin.yml").decode("utf-8").splitlines()
            declared = [line.partition(":")[2].strip().strip("\"'")
                        for line in metadata if line.startswith("version:")]
            if declared != [version]:
                raise ValueError(f"{jar}: plugin.yml version does not match the build stamp")

            if sha256(archive.read("libs/OculusPacketAPI.jar")).hexdigest() != packetapi_sha256:
                raise ValueError(f"{jar}: incorrect bundled OculusPacketAPI SHA-256")
            if archive.read("pack/OculusAI-pack.zip") != resource_pack.read_bytes():
                raise ValueError(f"{jar}: incorrect bundled resource pack")
    except BadZipFile as error:
        raise ValueError(f"{jar}: not a valid JAR") from error


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--version", default=properties(
        (PLUGIN / "gradle.properties").read_text(encoding="utf-8"))["pluginVersion"])
    parser.add_argument("--build-dir", type=Path, default=PLUGIN / "build")
    parser.add_argument("--flavour", choices=FLAVOURS, action="append")
    args = parser.parse_args()
    packetapi = PLUGIN.parent / "packetapi"
    packet_version = properties((packetapi / "gradle.properties").read_text(encoding="utf-8"))["version"]
    candidates = list((packetapi / "build" / "libs").glob(f"*-{packet_version}.jar"))
    if len(candidates) != 1:
        parser.error("Expected one built OculusPacketAPI JAR")
    digest = sha256(candidates[0].read_bytes()).hexdigest()
    try:
        for flavour in args.flavour or FLAVOURS:
            jar = args.build_dir / "libs" / f"OculusAI-{args.version}-{flavour}.jar"
            verify(jar, args.version, flavour, args.build_dir / "pack" / "OculusAI-pack.zip", digest)
            print(f"{jar.name}: build stamp, OculusPacketAPI and resource pack verified")
    except (OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
