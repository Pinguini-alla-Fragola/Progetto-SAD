# Aggiornamento del database

Questa guida serve quando Flyway ferma l’aggiornamento di un database
PostgreSQL già in uso. Prima di applicare nuovi vincoli, PICUS controlla
che i dati esistenti siano compatibili. La procedura permette di individuare
le anomalie, correggerle e verificare l’aggiornamento su una copia del database.

## Procedura

Prima dell'upgrade fare un backup e provare il ripristino su una copia, con la
procedura di [Backup e ripristino](esercizio-e-privacy.md#backup-e-ripristino). Eseguire
il controllo in sola lettura [preflight-richieste.sql](../../scripts/db/preflight-richieste.sql),
utilizzabile da V6 in poi, prima su quella copia e poi con le scritture applicative
sospese. Lo script contiene metacomandi del client `psql` e va eseguito così:

```powershell
Get-Content -Raw scripts/db/preflight-richieste.sql | docker compose exec -T picus-db psql -U picus -d picus -v ON_ERROR_STOP=1
```

Su V6–V9 viene eseguito il report dei contatti ancora aperti. La tabella degli
avvisi non esiste prima di V10: lo script verifica la sua presenza e segnala
esplicitamente che i due controlli sugli avvisi non sono applicabili, senza
interrompersi con `ON_ERROR_STOP=1`. Da V10 esegue anche quei due report.

Il risultato deve contenere zero righe in ogni report eseguito. Il callback
Flyway ripete il controllo prima di V11 e V13 e ferma l'upgrade con un messaggio
operativo se trova anomalie, prima di creare il relativo vincolo. Non modifica
lo storico né il checksum delle migrazioni precedenti.

Con due contatti `IN_ATTESA` sulla stessa pratica, non scegliere un vincitore
per data o UUID. Il Banco raccoglie i riscontri effettivi dai destinatari e
li fa registrare tramite il normale comando di risposta della versione
precedente (prima di sospendere le scritture). Una risposta negativa conserva
la pratica Presa in carico e il contatto nello storico. Ripetere il preflight
finché rimane al massimo un contatto aperto, poi sospendere le scritture e
aggiornare. Non trasformare una mancata risposta in indisponibilità.
Se i riscontri non sono ottenibili, rinviare l'upgrade e coinvolgere il PO
per [Q-19](open-questions.md#q-19-erogatore-senza-risposta).
Non chiudere d'ufficio i contatti per superare il controllo: il ritiro esiste
solo da V37, come comando del Banco su una pratica Presa in carico.

Per avvisi orfani, duplicati o indirizzati ad altri account, sospendere
l'upgrade e far verificare al responsabile dei dati ogni riga riportata.
Conservare gli originali in un archivio di audit fuori dalla casella operativa
e concordare una correzione puntuale e tracciata prima di ripetere il controllo.
Il software non riassegna né elimina automaticamente avvisi già consegnati.
Ripristino e aggiornamento devono essere provati sulla copia riconciliata
prima del database condiviso; non usare `flyway repair` per aggirare il controllo.

L'aggiornamento a V35 mette in coda gli erogatori già revocati che hanno ancora
pratiche In programmazione o Confermate. Al primo passaggio della ripresa, circa
un minuto dopo l'avvio, quelle pratiche diventano Annullate con il motivo della
revoca e gli avvisi a Banco, OPT titolare ed erogatore.

Durante l'aggiornamento a V14, PostgreSQL verifica lo stato, l'assegnazione
e i dettagli degli accordi già presenti. Se trova una riga incoerente,
interrompe la migrazione e conserva i dati. Riconciliare le righe con i dati
concordati e verificare l'aggiornamento su una copia prima di riprenderlo.

L'aggiornamento a V37 segna come ritirati i contatti rimasti in attesa su
pratiche già uscite dalla ricerca (annullate o rifiutate). Non invia avvisi
agli erogatori e non tocca i contatti delle pratiche Prese in carico.

## Email degli account (V43)

Da V43 l'email identifica l'account senza distinguere maiuscole e minuscole.
La migrazione scrive gli indirizzi in minuscolo e crea l'indice unico su
`lower(email)`. Se due account hanno lo stesso indirizzo scritto in modo
diverso, per esempio `Mario@x.it` e `mario@x.it`, la migrazione si ferma prima
di modificare qualsiasi riga. Il messaggio indica quanti indirizzi sono
coinvolti, non quali. Con lo schema precedente nessuno dei due account riesce
ad accedere, perché il login trova due account per lo stesso indirizzo.

Prima dell'upgrade eseguire il controllo in sola lettura
[preflight-utenze.sql](../../scripts/db/preflight-utenze.sql), utilizzabile da V1
a V42, prima su una copia del database e poi con le scritture applicative
sospese. Lo script non usa metacomandi di `psql` e funziona con qualsiasi
client SQL:

```powershell
Get-Content -Raw scripts/db/preflight-utenze.sql | docker compose exec -T picus-db psql -U picus -d picus -v ON_ERROR_STOP=1
```

Il primo report elenca gli account in conflitto con identificativo, email,
nome, ruolo e stato. Il secondo conta, per ogni account, le righe delle altre
tabelle che lo richiamano: pratiche, contatti, comunicazioni, storico e profili.
Entrambi devono restituire zero righe prima di ripetere l'upgrade.

Per ogni indirizzo il responsabile dei dati e il Banco decidono, sentite le
persone interessate, quale account tiene l'indirizzo. Non eliminare né unire
account e non spostare righe da un account all'altro: ogni account conserva il
proprio identificativo, il ruolo, lo stato e tutto ciò che lo richiama.
All'altro account si assegna un indirizzo diverso, concordato con il suo
titolare e verificato con lui, con lo script
[cambia-email-account.sql](../../scripts/db/cambia-email-account.sql), provato
prima sulla copia:

```powershell
Get-Content -Raw scripts/db/cambia-email-account.sql | docker compose exec -T picus-db psql -U picus -d picus -v ON_ERROR_STOP=1 -v account_id=<account_id> -v nuova_email=<nuovo indirizzo>
```

In una sola transazione lo script blocca l'account, rifiuta un indirizzo già
usato da un altro account anche con maiuscole diverse, scrive il nuovo
indirizzo in minuscolo, chiude i link di attivazione e di recupero password
ancora aperti, inviati al vecchio indirizzo, e chiude le sessioni aperte. Se un
controllo fallisce non cambia nulla. Per un account in attesa di attivazione,
dopo l'aggiornamento il Banco usa "Reinvia invito" nella gestione utenze: il
nuovo link arriva all'indirizzo verificato, quello vecchio non funziona più.
Un account attivo accede subito con il nuovo indirizzo e la password di sempre.
Lo script accetta solo indirizzi ASCII nella forma che l'applicazione accetta
(una sola `@`, un punto nel dominio, niente spazi, al massimo 254 caratteri):
per questi la minuscola calcolata dal database coincide con quella
dell'applicazione. Se il titolare può usare solo un indirizzo con altri
caratteri, rinviare l'upgrade e coinvolgere il PO.

Se un account non serve più, il Banco lo revoca dall'applicazione dopo
l'aggiornamento: la revoca conserva i riferimenti. Se per un account non si
riesce a concordare un altro indirizzo, rinviare l'upgrade e coinvolgere il PO.
Ripetere il controllo finché non restituisce zero righe, poi aggiornare la
copia e infine il database condiviso. Non modificare V43 e non usare
`flyway repair` per aggirare il controllo.

## Storico dei cambi di stato (V97)

Da V97 lo storico delle richieste accetta solo i passaggi del
[ciclo di vita](../adr/ADR-002-ciclo-di-vita-richiesta.md). L'applicazione li
verifica già prima di salvare: una riga diversa può venire solo da uno script
eseguito sul database. Se ne trova una, la migrazione si ferma e conserva i dati.

Prima dell'upgrade eseguire questo controllo in sola lettura, utilizzabile da
V36 in poi. Deve restituire zero righe:

```sql
select stato_da, stato_a, count(*) from richieste_transizioni
where stato_da is not null and (stato_da, stato_a) not in (
    ('CREATA', 'PRESA_IN_CARICO'), ('CREATA', 'ANNULLATA'),
    ('PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE'), ('PRESA_IN_CARICO', 'RIFIUTATA'), ('PRESA_IN_CARICO', 'ANNULLATA'),
    ('IN_PROGRAMMAZIONE', 'CONFERMATA'), ('IN_PROGRAMMAZIONE', 'RIFIUTATA'), ('IN_PROGRAMMAZIONE', 'ANNULLATA'),
    ('CONFERMATA', 'ANNULLATA'), ('RIFIUTATA', 'ANNULLATA'))
group by stato_da, stato_a;
```

Se restituisce righe, rinviare l'upgrade e ricostruire con il Banco i passaggi
reali della richiesta. Non cancellare righe dello storico per superare il
controllo.

## Migrazioni che eliminano dati

Queste migrazioni cancellano tabelle o colonne e i dati che contengono non si
recuperano dall'applicazione. Prima di aggiornare un'installazione che non le
ha ancora applicate, fare il backup e provarne il ripristino su una copia; se
quei dati servono ancora, esportarli dal backup prima di aggiornare.

| Versione | Cosa si perde |
| --- | --- |
| V66 | La tabella `catalogo_fasce_offerta`: le fasce di disponibilità delle misure pubblicate dalle OPT. Data e ora si concordano ora con le proposte di appuntamento. |
| V69 | La colonna `codice_fiscale` dei profili OPT. Il codice fiscale degli operatori resta. |
| V71 | Le schede e i conteggi del monitoraggio trimestrale nel modello precedente e le categorie configurate dal Banco (sette tabelle `monitoraggio_*`). Erano dati di prova (decisione del 7 dicembre 2026). |
| V75 | La colonna `orari_apertura` dei profili OPT. |
| V76 | La colonna `referente_email` dei profili OPT: gli avvisi arrivano all'email di accesso. |
| V88 | I conteggi delle aperture delle email per account della V86 (tabelle `comunicazioni_aperture_destinatari`, `comunicazioni_aperture_mensili`, `comunicazioni_aperture_token` e `comunicazioni_aperture_invii`): la misurazione conta ora le aperture complessive di ogni invio. Erano dati di collaudo. |
| V89 | La colonna `tipologia_operatore` delle schede trimestrali. Prima di toglierla la migrazione la copia in `monitoraggio_schede_figure`: ogni scheda di operatore già inviata dichiara la sua tipologia come unica figura professionale, con tutte le ore del trimestre. Lo stesso fa la V3 del servizio di rendicontazione. |

Una nuova migrazione con `drop table` o `drop column` aggiunge la sua riga a
questa tabella nella stessa PR.
