#!/bin/sh
set -eu
package=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
# Distro Python sees the distro GTK introspection modules even if a custom
# Python install appears earlier on the user's PATH.
exec /usr/bin/python3 "$package/launcher.py" "$@"
