#!/bin/zsh
set -eu
cd -- "${0:A:h}"
python3 - <<'PY'
from pathlib import Path
import datetime, json, os, shutil, tempfile
home = Path.home()
game = home/'Library/Application Support/minecraft'
dest = game.parent/'T3Craft'
version = 'fabric-loader-0.20.1-26.4.1'
profile = game/'launcher_profiles.json'
if not (game/'versions'/version/(version+'.json')).is_file():
    raise SystemExit("Fabric Loader 0.20.1 for Minecraft 26.4.1 is missing. See the README.")
if dest.is_symlink() or (dest/'mods').is_symlink() or dest.resolve()==game.resolve():
    raise SystemExit("Blockshell needs a separate game directory.")
raw = profile.read_bytes()
config = json.loads(raw)
key = 't3craft2641'
entry = config['profiles'].get(key)
if entry:
    if entry.get('gameDir')!=str(dest) or entry.get('lastVersionId')!=version:
        raise SystemExit("The existing profile has different settings. No changes made.")
if not entry or entry.get("name")=="T3Craft 26.4.1":
    now = datetime.datetime.now(datetime.timezone.utc)
    backup = home/'Documents/Minecraft Backups'/now.strftime('launcher_%Y%m%d_%H%M%S')
    backup.mkdir(mode=0o700,parents=True)
    shutil.copy2(profile,backup/profile.name)
    if entry:
        entry['name']='Blockshell 26.4.1'
    else:
        config['profiles'][key] = dict(name='Blockshell 26.4.1',type='custom',icon='Crafting_Table',
            created=now.isoformat(timespec='milliseconds').replace('+00:00','Z'),
            lastUsed='1970-01-01T00:00:00.000Z',lastVersionId=version,gameDir=str(dest))
    with tempfile.NamedTemporaryFile('w',dir=game,delete=False) as t:
        json.dump(config,t,indent=2)
    if profile.read_bytes()!=raw:
        raise SystemExit("The launcher updated the profiles. Quit the launcher and try again.")
    os.replace(t.name,profile)
(dest/'mods').mkdir(parents=True,exist_ok=True)
jar = Path('dist/blockshell-0.8.2.jar')
if not any(any((dest/'mods').glob(pattern)) for pattern in ('blockshell-*.jar','t3craft-*.jar')):
    if not jar.exists():
        jar = Path('build/libs')/jar.name
    if not jar.exists():
        raise SystemExit("Download the Blockshell JAR into the profile's mods folder or run ./gradlew build.")
    shutil.copy2(jar,dest/'mods'/jar.name)
if not (dest/'mods/fabric-api-0.170.0+26.4.1.jar').exists():
    raise SystemExit("Fabric API 0.170.0+26.4.1 is missing. See the README.")
print("Blockshell 26.4.1 is ready. Open Minecraft Launcher.")
PY
