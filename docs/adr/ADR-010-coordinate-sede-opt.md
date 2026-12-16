# ADR-010 · Localizzazione delle sedi delle OPT

- **Stato** Accettato
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Localizzazione delle sedi](../altro/esercizio-e-privacy.md#localizzazione-delle-sedi-delle-opt) · [PR #250](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/250)

## Problema

Il Banco deve visualizzare le sedi delle OPT sulla mappa. Gli indirizzi inseriti liberamente possono risultare incompleti o difficili da localizzare.

## Decisione

PICUS utilizza **Photon**, basato sui dati di **OpenStreetMap**, per suggerire gli indirizzi durante la digitazione.

La OPT seleziona l’indirizzo desiderato e PICUS salva nel database le coordinate associate alla sede.

## Conseguenze

La mappa utilizza le coordinate già disponibili nel sistema. Un’interruzione di Photon impedisce temporaneamente la ricerca di nuovi indirizzi, mentre le sedi già registrate restano consultabili.
