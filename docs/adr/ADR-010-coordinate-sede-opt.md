# ADR-010: Calcolare le coordinate quando l’OPT salva la sede

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Localizzazione delle sedi](../esercizio-e-privacy.md#localizzazione-delle-sedi-delle-opt) · [PR #250](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/250)

## Problema

Per mostrare una sede sulla mappa, PICUS deve ricavare le coordinate da un indirizzo. Serve decidere quali dati inviare al servizio esterno e quando chiamarlo.

## Decisione

Quando l’OPT salva la sede, PICUS invia a Nominatim solo via, civico, comune e provincia. L’applicazione informa l’OPT del passaggio e salva indirizzo e coordinate in PostgreSQL.

## Conseguenze

La mappa del Banco usa le coordinate già salvate. Se il servizio è indisponibile, l’aggiornamento della sede va riprovato.

## Aggiornamento del 2026-12-08

La sede ora si sceglie da un elenco di indirizzi suggeriti mentre l’OPT scrive, e Nominatim non ammette la ricerca durante la scrittura. Il servizio diventa Photon, sugli stessi dati OpenStreetMap: riceve il testo scritto e il comune dell’OPT, e restituisce indirizzi con le coordinate. PICUS salva solo un indirizzo suggerito e firmato dal server, quindi il salvataggio non chiama più il servizio esterno. Se il servizio è indisponibile, non si possono cercare indirizzi nuovi, mentre la sede già salvata resta valida.
