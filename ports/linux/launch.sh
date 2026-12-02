#!/bin/sh
set -eu
launcher=$(readlink -f -- "$0")
package=${launcher%/*}
# Distro Python sees the distro GTK introspection modules even if a custom
# Python install appears earlier on the user's PATH.
exec /usr/bin/python3 "$package/launcher.py" "$@"
