# Convenzioni per le migrazioni del database

Questa guida vale per le nuove migrazioni Flyway. Le versioni già applicate
non si modificano: una correzione allo schema è sempre una nuova versione.

## Dove si scrivono

- Le nuove migrazioni vanno in `src/main/resources/db/migration`. Applicazione
  e test usano solo PostgreSQL, quindi lo script può usare la sintassi di
  PostgreSQL.
- `src/main/resources/db/postgresql` contiene le versioni storiche V4, V5,
  V11, V15 e V21, nate quando i test giravano anche su H2. Non va esteso.
- Il nome del file segue `V<numero>__<descrizione_in_minuscolo>.sql`. Ogni PR
  usa l'intervallo di versioni che le è stato assegnato, così due PR aperte
  insieme non prendono lo stesso numero.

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

- I valori ammessi da un vincolo `check` coincidono con l'enum Java
  corrispondente, oppure la differenza è motivata nella PR.
- Una migrazione che aggiunge un vincolo su dati esistenti ha un controllo
  preventivo o una procedura in [Aggiornamento del database](aggiornamento-database.md).
- Per modifiche a tabelle, colonne e FK, confrontare con il database migrato lo
  [schema ER e le viste dei moduli](architecture/README.md#diagrammi).
  Se una FK attraversa due moduli, aggiornare anche la
  [matrice dei proprietari](architecture/proprieta-dati.md).
