"""Colori e indicatore di attesa per i comandi locali di PICUS."""

from contextlib import contextmanager
from functools import cache
from itertools import cycle
import os
from shutil import get_terminal_size
import sys
from threading import Event, Thread


AZZURRO = "1;36"
BLU = "94"
VERDE = "1;32"
GIALLO = "1;33"
ROSSO = "1;31"


@cache
def abilita_vt_windows(descrittore):
    import ctypes
    from ctypes import wintypes
    import msvcrt

    handle = wintypes.HANDLE(msvcrt.get_osfhandle(descrittore))
    modo = wintypes.DWORD()
    console = ctypes.windll.kernel32
    if not console.GetConsoleMode(handle, ctypes.byref(modo)):
        return False
    sequenze_vt = 0x0004
    return bool(modo.value & sequenze_vt or console.SetConsoleMode(handle, modo.value | sequenze_vt))


def supporta_ansi(flusso):
    if not flusso.isatty() or os.environ.get("NO_COLOR") or os.environ.get("TERM") == "dumb":
        return False
    if os.name != "nt":
        return True
    try:
        return abilita_vt_windows(flusso.fileno())
    except (OSError, ValueError):
        return False


def colora(testo, colore, *, flusso=None):
    if flusso is None:
        flusso = sys.stdout
    return f"\x1b[{colore}m{testo}\x1b[0m" if supporta_ansi(flusso) else testo


def barra(completate, totale):
    larghezza = min(20, max(4, get_terminal_size().columns // 3))
    piene = completate * larghezza // totale
    return f"[{'#' * piene}{'-' * (larghezza - piene)}] {completate}/{totale}"


def _disegna_riga(flusso, testo, colore):
    # Lascia libera l'ultima colonna per evitare il ritorno a capo automatico.
    testo = testo[:max(0, get_terminal_size().columns - 1)]
    print(f"\r\x1b[2K\x1b[{colore}m{testo}\x1b[0m", end="", file=flusso, flush=True)


def completa_barra(totale):
    testo = f"{barra(totale, totale)}  Preparazione completata"
    if supporta_ansi(sys.stdout):
        _disegna_riga(sys.stdout, testo, VERDE)
        print(flush=True)
    else:
        print(testo, flush=True)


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
            _disegna_riga(flusso, f"[{simbolo}] {testo}...", AZZURRO)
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
