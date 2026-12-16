# ADR-004 · Utilizzo di un catalogo territoriale basato sui dati ISTAT

- **Stato** Accettato
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Catalogo territoriale della Campania](../architecture/catalogo-territoriale-campania.md) · [Regole per la ricerca dell’erogatore](../requirements/regole-funzionali.md#richiesta-e-accordo)

## Problema

Il Banco deve individuare gli erogatori disponibili nel comune della richiesta e nei comuni limitrofi, applicando un criterio uniforme.

## Decisione

PICUS utilizza un catalogo territoriale costruito a partire dai dati ufficiali **ISTAT** dei comuni della Campania.

Due comuni sono considerati limitrofi quando condividono un tratto di confine. Le relazioni tra comuni vengono calcolate in anticipo e conservate nel database.

## Conseguenze

La ricerca degli erogatori e la mappa utilizzano lo stesso criterio territoriale. La vicinanza amministrativa può comunque differire dalla distanza stradale o dal tempo di percorrenza.
