#!/bin/sh
# Installe Hydrogenoid pour l'utilisateur courant (sans droits administrateur) :
# copie dans ~/.local/opt/Hydrogenoid et ajoute une entrée au menu des applications.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
DEST="$HOME/.local/opt/Hydrogenoid"
mkdir -p "$HOME/.local/opt" "$HOME/.local/share/applications" "$HOME/.local/share/icons/hicolor/scalable/apps"
if [ "$HERE" != "$DEST" ]; then
    rm -rf "$DEST"
    cp -r "$HERE" "$DEST"
fi
cp "$DEST/hydrogenoid.svg" "$HOME/.local/share/icons/hicolor/scalable/apps/hydrogenoid.svg"
cat > "$HOME/.local/share/applications/hydrogenoid.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=Hydrogenoid
GenericName=Boîte à rythmes
Comment=Boîte à rythmes compatible Hydrogen
Exec=$DEST/bin/Hydrogenoid
Icon=hydrogenoid
Categories=AudioVideo;Audio;Midi;
Terminal=false
DESKTOP
update-desktop-database "$HOME/.local/share/applications" 2>/dev/null || true
echo "Hydrogenoid est installé dans $DEST (menu des applications : Hydrogenoid)."
