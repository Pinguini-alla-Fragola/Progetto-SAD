# Catalogo dei luoghi di nascita

`luoghi-nascita.csv` elenca i codici catastali (Belfiore) usati nel codice fiscale: i comuni italiani, anche quelli
soppressi, e gli Stati esteri. Serve a verificare la coerenza del codice fiscale di un Operatore (#361).

| Colonna | Contenuto |
| --- | --- |
| `codice` | codice catastale: lettera e tre cifre per un comune, `Z` e tre cifre per uno Stato estero |
| `denominazione` | nome del comune o dello Stato |
| `tipo` | `C` comune, `S` Stato estero |
| `dal`, `al` | periodo in cui il nome è valido; `9999-12-31` se è ancora in uso. Vuoto per gli Stati |

Uno stesso codice può comparire con più nomi (per esempio `A001`: Abano, poi Abano Terme). Il nome corrente è
quello con `al` più recente.

## Fonti

Anagrafe Nazionale della Popolazione Residente (Ministero dell'Interno),
<https://www.anagrafenazionale.interno.it/area-tecnica/tabelle-di-decodifica/>, scaricate il 6 dicembre 2026:

- `ANPR_archivio_comuni.csv` (ultimo aggiornamento del sito: 5 giugno 2026): colonne `CODCATASTALE`,
  `DENOMINAZIONE_IT`, `DATAISTITUZIONE`, `DATACESSAZIONE`. Una riga per coppia codice e denominazione, con il periodo
  complessivo.
- `tabella_2_statiesteri.xlsx`: colonne `CODAT` (codice catastale) e `DENOMINAZIONEISTAT`; solo le righe con
  `NASCITA = S`, cioè utilizzabili come luogo di nascita.

Per aggiornare il catalogo si rigenerano le righe dalle stesse due tabelle e si sostituisce il file, annotando qui la
nuova data.
