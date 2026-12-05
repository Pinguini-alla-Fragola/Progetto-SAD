"""Colori e indicatore di attesa per i comandi locali di PICUS."""

from contextlib import contextmanager
from itertools import cycle
import os
import sys
from threading import Event, Thread


AZZURRO = "1;36"
BLU = "94"
VERDE = "1;32"
GIALLO = "1;33"
ROSSO = "1;31"


def supporta_ansi(flusso):
    if not flusso.isatty() or os.environ.get("NO_COLOR") or os.environ.get("TERM") == "dumb":
        return False

    if os.name == "nt":
        # Abilita le sequenze VT anche nella console Windows classica.
        import ctypes
        from ctypes import wintypes
        import msvcrt

        try:
            handle = wintypes.HANDLE(msvcrt.get_osfhandle(flusso.fileno()))
        except (OSError, ValueError):
            return False
        modo = wintypes.DWORD()
        console = ctypes.windll.kernel32
        if not console.GetConsoleMode(handle, ctypes.byref(modo)):
            return False
        sequenze_vt = 0x0004
        return bool(modo.value & sequenze_vt or console.SetConsoleMode(handle, modo.value | sequenze_vt))

    return True


def colora(testo, colore, *, flusso=None):
    if flusso is None:
        flusso = sys.stdout
    return f"\x1b[{colore}m{testo}\x1b[0m" if supporta_ansi(flusso) else testo


def barra(completate, totale):
    larghezza = 20
    piene = completate * larghezza // totale
    riempimento = colora("#" * piene, VERDE)
    return f"[{riempimento}{'-' * (larghezza - piene)}] {completate}/{totale}"


@contextmanager
def attivita(testo):
    flusso = sys.stdout
    if not supporta_ansi(flusso):
        print(f"{testo}...", file=flusso, flush=True)
        yield
        return

    fine = Event()

    def anima():
        for simbolo in cycle("|/-\\"):
            print(f"\r\x1b[{AZZURRO}m[{simbolo}]\x1b[0m {testo}...", end="", file=flusso, flush=True)
            if fine.wait(0.12):
                return

    spinner = Thread(target=anima, daemon=True)
    spinner.start()
    try:
        yield
    finally:
        fine.set()
        spinner.join()
        print("\r\x1b[2K", end="", file=flusso, flush=True)
