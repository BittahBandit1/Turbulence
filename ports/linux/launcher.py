#!/usr/bin/env python3
"""GTK entry point for Turbulence on Linux."""
import fcntl
import os
from pathlib import Path
import re
import subprocess
import sys

import gi
gi.require_version("Gdk", "3.0")
gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gio, GLib, Gtk


PACKAGE = Path(__file__).resolve().parent
DATA = Path(os.environ.get("XDG_DATA_HOME") or Path.home() / ".local/share") / "turbulence"
IMAGES = (".iso", ".gcm", ".ciso")


class Launcher(Gtk.Window):
    def __init__(self, module, image):
        super().__init__(title="Turbulence")
        self.module = module
        self.image = None
        self.child = None
        self.building = False
        self.game = DATA / "game"
        self.log = DATA / "launcher.log"
        self.set_default_size(510, 208)
        self.set_resizable(False)
        self.connect("delete-event", self.close_requested)

        content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=16, margin=24)
        self.add(content)
        title = Gtk.Label(xalign=0)
        title.set_markup("<span size='xx-large' weight='bold'>Turbulence</span>")
        content.pack_start(title, False, False, 0)
        self.status = Gtk.Label(xalign=0)
        self.status.set_line_wrap(True)
        content.pack_start(self.status, True, True, 0)

        buttons = Gtk.ButtonBox()
        buttons.set_layout(Gtk.ButtonBoxStyle.EXPAND)
        self.choose = self.button(buttons, "Choose Disc…", self.choose_disc)
        self.play = self.button(buttons, "Play", self.start)
        self.log_button = self.button(buttons, "Open Log", lambda _: self.open_file(self.log))
        self.button(buttons, "Setup Help", lambda _: self.open_file(PACKAGE / "README.txt"))
        content.pack_end(buttons, False, False, 0)

        self.drag_dest_set(Gtk.DestDefaults.ALL, [], Gdk.DragAction.COPY)
        self.drag_dest_add_uri_targets()
        self.connect("drag-data-received", self.receive_drop)
        self.refresh()
        if image and not self.installed():
            GLib.idle_add(self.accept, image)

    @staticmethod
    def button(box, label, callback):
        button = Gtk.Button(label=label)
        button.connect("clicked", callback)
        box.add(button)
        return button

    def installed(self):
        return (self.game / "sys/main.dol").is_file()

    def ready(self):
        return self.installed() and self.module.is_file()

    def refresh(self, message=None):
        installed, ready = self.installed(), self.ready()
        if message is None:
            if ready:
                message = "Sonic Riders is ready to play."
            elif installed:
                message = "Build the game once for this launcher package."
            else:
                message = "Choose or drop your Sonic Riders USA revision 0 disc image."
        self.status.set_text(message)
        self.choose.set_sensitive(self.child is None and not installed)
        self.play.set_sensitive(self.child is None and (installed or self.image is not None))
        self.play.set_label("Play" if ready else "Build Game")
        self.log_button.set_sensitive(self.log.is_file())

    def choose_disc(self, _button):
        picker = Gtk.FileChooserNative.new("Choose a Sonic Riders disc", self,
                                          Gtk.FileChooserAction.OPEN, "Open", "Cancel")
        images = Gtk.FileFilter()
        images.set_name("GameCube disc images")
        for extension in IMAGES:
            images.add_pattern("*" + extension)
            images.add_pattern("*" + extension.upper())
        picker.set_filter(images)
        if picker.run() == Gtk.ResponseType.ACCEPT:
            filename = picker.get_filename()
            if filename:
                self.accept(Path(filename))
        picker.destroy()

    def receive_drop(self, _widget, context, _x, _y, selection, _info, timestamp):
        uris = selection.get_uris()
        path = Gio.File.new_for_uri(uris[0]).get_path() if uris else None
        accepted = path and self.child is None and not self.installed()
        if accepted:
            self.accept(Path(path))
        Gtk.drag_finish(context, bool(accepted), False, timestamp)

    def accept(self, image):
        if self.child is not None or self.installed():
            return
        if image.suffix.lower() not in IMAGES:
            self.refresh("Choose an ISO, GCM or GameCube CISO image.")
            return
        if not image.is_file():
            self.refresh("Use Choose Disc to grant Turbulence access to your disc image.")
            return
        self.image = image
        self.start()

    def start(self, _button=None):
        if self.child is not None or (self.image is None and not self.installed()):
            return
        self.building = not self.ready()
        if self.building:
            args = [sys.executable, "-u", PACKAGE / "setup-game.py", DATA]
            if not self.installed():
                args.append(self.image)
            status = "Importing and building the game. This can take several minutes."
        else:
            args = [PACKAGE / "moderngekko-run", "--game", self.game, "--module", self.module,
                    "--user-dir", DATA / "user"]
            status = "Game running."
            if os.environ.get("WAYLAND_DISPLAY") and os.environ.get("XDG_SESSION_TYPE") != "x11":
                args.append("--wayland")
        try:
            with self.log.open("wb") as log:
                env = dict(os.environ)
                env.setdefault("SDL_GAMECONTROLLER_ALLOW_STEAM_VIRTUAL_GAMEPAD", "1")
                self.child = subprocess.Popen(args, cwd=DATA, env=env, stdin=subprocess.DEVNULL,
                                              stdout=log, stderr=subprocess.STDOUT)
        except OSError as error:
            self.refresh(f"Could not start {'setup' if self.building else 'the game'}: {error.strerror}")
            return
        self.refresh(status)
        GLib.timeout_add(500, self.poll)

    def poll(self):
        code = self.child.poll()
        if code is None:
            return GLib.SOURCE_CONTINUE
        self.child = None
        if code or (self.building and not self.ready()):
            self.refresh("Setup failed. Open the log for details and try again." if self.building
                         else "The game closed with an error. Open the log for details.")
        else:
            self.refresh()
        return GLib.SOURCE_REMOVE

    def open_file(self, path):
        try:
            Gio.AppInfo.launch_default_for_uri(path.as_uri(), None)
        except GLib.Error:
            self.refresh(f"Open this file to view it: {path}")

    def close_requested(self, *_):
        if self.child is not None:
            self.refresh("Wait for setup to finish before closing." if self.building
                         else "Close the game before closing the launcher.")
            return True
        Gtk.main_quit()
        return False


def main():
    DATA.mkdir(parents=True, exist_ok=True)
    with (DATA / "launcher.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("The Turbulence launcher is already open.")
        identity = (PACKAGE / "build-id.txt").read_text(encoding="ascii").strip()
        if not re.fullmatch("[0-9a-f]{64}", identity):
            sys.exit("Extract all files from the Turbulence archive before launching.")
        module = DATA / "modules" / identity / "gGXEE8P_recomp.so"
        image = Path(sys.argv[1]).resolve() if len(sys.argv) == 2 else None
        launcher = Launcher(module, image)
        launcher.show_all()
        Gtk.main()


if __name__ == "__main__":
    try:
        main()
    except OSError as error:
        sys.exit(str(error))
