"""Entry script for the packaged app (PyInstaller needs a file, not a module)."""

from mediaserver.app import main

raise SystemExit(main())
