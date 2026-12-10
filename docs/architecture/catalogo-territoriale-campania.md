# Catalogo territoriale della Campania e adiacenze amministrative

Questo documento descrive le fonti ufficiali ISTAT, le convenzioni sui codici e la regola operativa adottata da PICUS per popolare l'intero territorio della Campania (`V27__catalogo_comuni_campania.sql` e `src/main/resources/static/dati/comuni-campania-istat-2026.json`).

## Fonti ufficiali e licenza

- **Edizione di riferimento**: **1° gennaio 2026** (coerente tra elenco amministrativo e confini geografici).
- **Elenco ufficiale dei comuni, province e città metropolitane**: [Codici statistici delle unità amministrative territoriali](https://www.istat.it/classificazione/codici-dei-comuni-delle-province-e-delle-regioni/) — permalink `Elenco-comuni-italiani.xlsx` (`550` comuni con codice regione `15`).
- **Confini amministrativi comunali**: [Confini delle unità amministrative a fini statistici](https://www.istat.it/notizia/confini-delle-unita-amministrative-a-fini-statistici-al-1-gennaio-2018-2/) — pacchetto generalizzato al 1° gennaio 2026 `Limiti01012026_g.zip` (`Com01012026_g_WGS84`, proiezione `WGS_1984_UTM_Zone_32N`).
- **Licenza**: ISTAT pubblica i dati con licenza [Creative Commons Attribuzione 4.0 Internazionale (CC BY 4.0)](https://www.istat.it/note-legali/).

## Codici ISTAT e raccordo con i codici storici

La colonna `codice_istat` in `catalogo_comuni` è memorizzata come stringa `varchar(6)` con vincolo di unicità e controllo sul formato `^[0-9]{6}$` per preservare gli zeri iniziali di tutti i `550` comuni campani (`061001`–`065158`).

Per mantenere integri tutti i riferimenti già salvati in `richieste`, `utenze_profili_opt`, `utenze_profili_operatore` e `catalogo_adiacenze` senza duplicare i comuni:

| Comune | Codice storico (`codice`) | Codice ISTAT (`codice_istat`) | Territorio sovracomunale |
|---|---|---|---|
| Napoli | `napoli` | `063049` | Città metropolitana di Napoli (`NA`) |
| Portici | `portici` | `063059` | Città metropolitana di Napoli (`NA`) |
| Pozzuoli | `pozzuoli` | `063060` | Città metropolitana di Napoli (`NA`) |
| Altri 547 comuni | `codice_istat` (es. `061005`, `063061`) | `codice_istat` | Provincia / Città metropolitana di appartenenza |

Le ricerche lato catalogo (`cercaComune`) accettano sia il codice storico (`napoli`, `portici`, `pozzuoli`) sia il codice ISTAT a 6 cifre (`063049`, `063059`, `063060`) risolvendolo sull'unico record canonico.

La corrispondenza tra codici storici e codici ISTAT si scrive in un solo punto, `CODICI_STORICI` di `scripts/genera_catalogo_campania.py`, che genera sia il catalogo SQL sia il GeoJSON della mappa con `codiceCatalogo` per ogni comune. Il browser usa solo `codiceCatalogo` e i codici del catalogo restituiti dal server, senza una propria tabella di alias.

## Regola operativa delle adiacenze (`catalogo_adiacenze`)

Per la prima versione PICUS adotta l'**adiacenza amministrativa basata su tratto di confine condiviso**:

1. **Segmento condiviso**: due comuni campani sono registrati come limitrofi (`comune_a < comune_b`) se e solo se i rispettivi poligoni condividono almeno un lato di confine di lunghezza positiva (`1.508` coppie complessive nella Campania ISTAT 2026).
2. **Contatti in un solo punto**: i comuni che si toccano esclusivamente in un vertice puntiforme senza lato condiviso (`31` coppie in Campania, ad esempio `063058 Pompei` e `063074 Sant'Antonio Abate` oppure `061022 Caserta` e `061067 Recale`) **non** sono considerati limitrofi.
3. **Isole**:
   - I comuni insulari privi di confini terrestri condivisi non hanno righe in `catalogo_adiacenze` (`063061 Procida` ha `0` comuni limitrofi; eventuali opzioni a distanza del Centro PICUS restano disponibili quando la misura lo consente).
   - I comuni appartenenti a isole pluricomunali mantengono esclusivamente i confini terrestri interni all'isola (`Capri` ↔ `Anacapri`; i sei comuni dell'isola d'Ischia secondo i confini terrestri reciproci). Collegamenti marittimi o tempi di percorrenza sono eventuali estensioni future.
4. **Confine regionale**: il catalogo territoriale della versione corrente copre la Regione Campania; per i comuni lungo il confine regionale sono censite le adiacenze con gli altri comuni campani, mentre le estensioni extraregionali potranno essere aggiunte in un rilascio successivo.

## Rigenerazione degli artefatti

Lo script Python (solo libreria standard Python 3) scarica le fonti ufficiali ISTAT, verifica l'allineamento 1-a-1 tra elenco e shapefile, riproietta le geometrie in WGS84 (`EPSG:4326`) preservando l'orientamento sferico di `d3-geo` per poligoni, multipoligoni e buchi interni, e rigenera la migrazione SQL e il GeoJSON statico:

```bash
python scripts/genera_catalogo_campania.py --cache-dir ../work/istat-cache --sql-out ../work/catalogo-comuni.sql
```

`V27__catalogo_comuni_campania.sql` è già applicata e non va rigenerata: cambiarne il contenuto modifica il checksum e Flyway rifiuta l'avvio sui database esistenti. Per questo `--sql-out` è obbligatorio e lo script si ferma se il file esiste già. Il file prodotto ripete lo schema di V27, comprese le `alter table`: per aggiornare il catalogo se ne ricava una nuova migrazione con le sole istruzioni necessarie.

Il GeoJSON porta anche la topologia che serve alla mappa, così il browser non la ricalcola: in ogni comune `adiacenti`, i codici di catalogo dei comuni con un lato di confine in comune, e in `confini` la costa con il confine regionale (`esterni`, i lati di un solo comune) e i confini tra province (`province`), già uniti in poche linee. Per ricalcolarla su un GeoJSON già generato, senza scaricare le fonti:

```bash
python scripts/genera_catalogo_campania.py --solo-topologia
```

Quando cambia la forma del file, la mappa lo chiede con un nuovo `?versione=` (`URL_CONFINI_CAMPANIA` in `mappa-erogatori.js`): il browser tiene i dati cartografici per una settimana.

## Rete stradale comunale su richiesta (`dati/strade/{codiceIstat}.json`)

Al momento della selezione di un comune nella mappa erogatori del Banco, l'interfaccia calcola i comuni adiacenti secondo la stessa regola del tratto di confine condiviso e carica su richiesta (con riuso della cache client) i file statici della rete stradale del comune selezionato e dei suoi comuni confinanti:

- **Fonte dati**: OpenStreetMap tramite estratto regionale di Geofabrik (`https://download.geofabrik.de/europe/italy/sud-latest-free.shp.zip`, layer `gis_osm_roads_free_1`).
- **Licenza e attribuzione**: [Open Database License (ODbL 1.0)](https://opendatacommons.org/licenses/odbl/) — attribuzione obbligatoria visibile in mappa `© OpenStreetMap contributors`.
- **Separazione dai confini ISTAT**: le geometrie comunali (`comuni-campania-istat-2026.json`, ISTAT CC BY 4.0) restano separate dalle geometrie stradali (`src/main/resources/static/dati/strade/{codiceIstat}.json`, ODbL 1.0) e non vengono importati edifici, civici, punti di interesse, cantieri o layer di connettività.
- **Ritaglio e rigenerazione**: ogni tratto stradale viene ritagliato geometricamente sui poligoni e multipoligoni ISTAT (inclusi eventuali buchi interni) così da escludere i segmenti nei comuni confinanti. Lo script salva i sorgenti scaricati fuori dal clone nella cartella passata con `--cache-dir` e genera tutti i 550 estratti comunali:

```bash
python scripts/genera_strade_campania.py --cache-dir ../work/osm-cache
```
