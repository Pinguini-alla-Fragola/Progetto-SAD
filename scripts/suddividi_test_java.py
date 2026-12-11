"""Divide le classi di test Java fra i job paralleli del CI e ne misura i tempi.

    dividi --parti N [--tempi tempi.json] --uscita DIR
        Scrive DIR/parte-1.txt ... DIR/parte-N.txt, da passare a Surefire con -Dsurefire.includesFile.
        Ogni classe di test finisce in una sola parte e nessuna resta fuori. Con i tempi di un'esecuzione
        precedente le parti durano circa uguale; una classe nuova pesa quanto la mediana delle altre.
        Senza tempi una classe che avvia Spring, PostgreSQL o Tomcat pesa più di una classe pura.

    tempi --uscita tempi.json DIR_REPORT...
        Somma i secondi dei report XML di Surefire (TEST-*.xml) per file di test, classi annidate comprese,
        e stampa quanti test sono stati eseguiti, falliti e saltati in tutte le parti.
"""
import argparse
import json
import re
import statistics
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RADICE = Path(__file__).resolve().parents[1]
SORGENTI_TEST = RADICE / "src/test/java"

# Stessi nomi che Surefire include per impostazione predefinita.
NOME_TEST = re.compile(r"^(Test\w*|\w+Test|\w+Tests|\w+TestCase)\.java$")
# Indizi di un test che avvia un contesto Spring, un container o un server: usati solo senza tempi misurati.
INTEGRAZIONE = re.compile(
    r'@Tag\("integrazione"\)|@IntegrazionePostgresql|@IntegrazioneTomcat'
    r"|@SpringBootTest|@WebMvcTest|@DataJdbcTest|Testcontainers|PostgreSQLContainer"
    r"|Tomcat|BlackBox|extends \w+(Base|Test)\b")
PESO_INTEGRAZIONE = 20.0
PESO_UNITARIO = 0.5


def classi_di_test(sorgenti=SORGENTI_TEST):
    """Percorsi relativi (con /) dei file che Surefire eseguirebbe, in ordine."""
    return sorted(f.relative_to(sorgenti).as_posix() for f in sorgenti.rglob("*.java") if NOME_TEST.match(f.name))


def pesi_stimati(classi, sorgenti=SORGENTI_TEST):
    pesi = {}
    for classe in classi:
        testo = (sorgenti / classe).read_text(encoding="utf-8", errors="replace")
        integrazione = INTEGRAZIONE.search(testo) is not None
        pesi[classe] = PESO_INTEGRAZIONE + testo.count("\n") / 50 if integrazione else PESO_UNITARIO
    return pesi


def pesi_misurati(classi, tempi):
    noti = [tempi[classe] for classe in classi if classe in tempi]
    if not noti:
        return None
    mediana = statistics.median(noti)
    return {classe: tempi.get(classe, mediana) for classe in classi}


def dividi(classi, pesi, parti):
    """Assegna ogni classe alla parte più leggera, dalla più pesante (LPT). Il risultato non dipende dall'ordine."""
    if parti < 1:
        raise ValueError("servono almeno una parte")
    carichi = [[0.0, i, []] for i in range(parti)]
    for classe in sorted(classi, key=lambda c: (-pesi[c], c)):
        parte = min(carichi, key=lambda carico: (carico[0], carico[1]))
        parte[0] += pesi[classe]
        parte[2].append(classe)
    return [sorted(carico[2]) for carico in carichi]


def suite_dei_report(cartelle):
    """Coppie (file di test, elemento testsuite) dei report XML di Surefire."""
    for cartella in cartelle:
        for report in sorted(Path(cartella).glob("TEST-*.xml")):
            nome = report.name[len("TEST-"):-len(".xml")].split("$")[0]
            classe = nome.replace(".", "/") + ".java"
            radice = ET.parse(report).getroot()
            for suite in [radice] if radice.tag == "testsuite" else radice.findall("testsuite"):
                yield classe, suite


def tempi_dai_report(cartelle):
    tempi = {}
    for classe, suite in suite_dei_report(cartelle):
        tempi[classe] = round(tempi.get(classe, 0.0) + float(suite.get("time") or 0), 3)
    return tempi


def conteggi_dai_report(cartelle):
    """Test eseguiti, falliti (errori compresi) e saltati, come nel riepilogo di Surefire."""
    conteggi = {"eseguiti": 0, "falliti": 0, "saltati": 0}
    for _, suite in suite_dei_report(cartelle):
        conteggi["eseguiti"] += int(suite.get("tests") or 0)
        conteggi["falliti"] += int(suite.get("failures") or 0) + int(suite.get("errors") or 0)
        conteggi["saltati"] += int(suite.get("skipped") or 0)
    return conteggi


def leggi_tempi(percorso):
    if not percorso or not Path(percorso).is_file():
        return {}
    try:
        dati = json.loads(Path(percorso).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return {k: float(v) for k, v in dati.items() if isinstance(v, (int, float))} if isinstance(dati, dict) else {}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    comandi = parser.add_subparsers(dest="comando", required=True)
    p_dividi = comandi.add_parser("dividi")
    p_dividi.add_argument("--parti", type=int, required=True)
    p_dividi.add_argument("--tempi")
    p_dividi.add_argument("--uscita", required=True)
    p_tempi = comandi.add_parser("tempi")
    p_tempi.add_argument("--uscita", required=True)
    p_tempi.add_argument("cartelle", nargs="+")
    argomenti = parser.parse_args(argv)

    if argomenti.comando == "tempi":
        tempi = tempi_dai_report(argomenti.cartelle)
        Path(argomenti.uscita).write_text(json.dumps(tempi, indent=1, sort_keys=True) + "\n", encoding="utf-8")
        conteggi = conteggi_dai_report(argomenti.cartelle)
        print(f"Test Java: {conteggi['eseguiti']} eseguiti, {conteggi['falliti']} falliti, {conteggi['saltati']} saltati, "
              f"in {len(tempi)} file di test ({sum(tempi.values()):.0f} s di classe in tutto).")
        return 0

    classi = classi_di_test()
    if not classi:
        print("Nessuna classe di test in src/test/java.", file=sys.stderr)
        return 1
    misurati = pesi_misurati(classi, leggi_tempi(argomenti.tempi))
    pesi = misurati or pesi_stimati(classi)
    uscita = Path(argomenti.uscita)
    uscita.mkdir(parents=True, exist_ok=True)
    origine = "tempi misurati" if misurati else "stima dai sorgenti"
    print(f"{len(classi)} classi di test in {argomenti.parti} parti ({origine}):")
    for numero, parte in enumerate(dividi(classi, pesi, argomenti.parti), start=1):
        (uscita / f"parte-{numero}.txt").write_text("".join(f"{classe}\n" for classe in parte), encoding="utf-8")
        print(f"  parte {numero}: {len(parte)} classi, peso {sum(pesi[c] for c in parte):.0f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
