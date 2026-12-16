# ADR-010 · Scegliere la sede della OPT tra gli indirizzi suggeriti da Photon

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Localizzazione delle sedi](../esercizio-e-privacy.md#localizzazione-delle-sedi-delle-opt) · [PR #250](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/250)

## Decisione aggiornata l’8 dicembre 2026

**PICUS cerca gli indirizzi con Photon mentre la OPT scrive e salva le coordinate dell’indirizzo
scelto.** Il Banco può quindi aprire la mappa usando i dati già presenti in PostgreSQL.

1. Il server invia a Photon il testo digitato, il comune della OPT e il riquadro geografico
   della Campania. Photon restituisce indirizzi e coordinate da OpenStreetMap.
2. PICUS indica la fonte dei suggerimenti nel modulo e firma ogni suggerimento per 30 minuti.
3. La OPT sceglie un indirizzo. Il server verifica la firma e la sessione e salva la sede senza
   interrogare di nuovo Photon.

Se Photon è indisponibile, la ricerca di nuovi indirizzi si interrompe. Le sedi già salvate
restano consultabili.

## Proposta iniziale

Il 3 dicembre la proposta prevedeva di inviare a Nominatim via, civico, comune e provincia al
salvataggio della sede, informando la OPT del passaggio. Un guasto avrebbe richiesto di ripetere
il salvataggio. La scelta dei suggerimenti durante la digitazione ha portato a Photon perché il
servizio pubblico di Nominatim esclude questo uso.
