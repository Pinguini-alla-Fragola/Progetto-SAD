# Convenzioni per le migrazioni del database

Questa guida vale per le nuove migrazioni Flyway. Le versioni già applicate
non si modificano: una correzione allo schema è sempre una nuova versione.

## Dove si scrivono

- Le nuove migrazioni vanno in `src/main/resources/db/migration`. Applicazione
  e test usano solo PostgreSQL, quindi lo script può usare la sintassi di
  PostgreSQL.
- `src/main/resources/db/postgresql` contiene le versioni storiche V4, V5,
  V11, V15 e V21, nate quando i test giravano anche su H2. Non va esteso.
- Il nome del file segue `V<numero>__<descrizione_in_minuscolo>.sql`. La
  versione è la successiva all'ultima presente su `main`. Se nel frattempo su
  `main` entra un'altra migrazione, al rebase si rinumera la propria sopra
  l'ultima versione di `main`: Flyway non applica una versione più bassa di
  una già eseguita.

## Nomi dei vincoli e degli indici

Ogni vincolo e ogni indice nuovo ha un nome esplicito. Un vincolo scritto in
linea senza nome riceve da PostgreSQL un nome generato, come
`richieste_stato_check`, e una migrazione successiva che lo deve togliere
dipende da quel nome.

| Oggetto | Forma | Esempio |
| --- | --- | --- |
| Vincolo `check` | `ck_<tabella>_<colonna o regola>` | `ck_richieste_stato` |
| Unicità | `uk_<tabella>_<colonne>` | `uk_catalogo_misure_codice` |
| Chiave esterna | `fk_<tabella>_<riferimento>` | `fk_richieste_misura` |
| Indice | `ix_<tabella>_<colonne>` | `ix_richieste_titolare` |

```sql
alter table richieste
    add constraint ck_richieste_stato
        check (stato in ('CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE',
                         'CONFERMATA', 'RIFIUTATA', 'ANNULLATA'));
```

I nomi già presenti nello schema restano come sono: rinominarli richiederebbe
una migrazione senza beneficio per chi usa l'applicazione.

## Controlli prima di aprire la PR

Java CI esegue `scripts/verifica_migrazioni.py` su ogni PR e fallisce, con file
e riga, se una migrazione nuova ha un nome o una versione non conformi, se un
vincolo `check`, `unique` o di chiave esterna non ha un nome con il prefisso
della tabella sopra, se un indice non inizia con `ix_` (o `uk_` se unico) o se
la PR modifica, rinomina o cancella una migrazione già presente. Segnala con
un avviso `drop table` e `drop column`. Si può lanciare anche in locale:
`python3 scripts/verifica_migrazioni.py --base origin/main`. Il controllo
guarda solo i file nuovi: i nomi già presenti nello schema non vanno corretti.

- I valori ammessi da un vincolo `check` coincidono con l'enum Java
  corrispondente, oppure la differenza è motivata nella PR.
- Una migrazione che aggiunge un vincolo su dati esistenti ha un controllo
  preventivo o una procedura in [Aggiornamento del database](aggiornamento-database.md).
- Per modifiche a tabelle, colonne e FK, confrontare con il database migrato lo
  [schema ER e le viste dei moduli](architecture/README.md#diagrammi).
  Se una FK attraversa due moduli, aggiornare anche la
  [matrice dei proprietari](architecture/proprieta-dati.md).
- Una migrazione con `drop table` o `drop column` aggiunge la sua riga in
  [Migrazioni che eliminano dati](aggiornamento-database.md#migrazioni-che-eliminano-dati).
