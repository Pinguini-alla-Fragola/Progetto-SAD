# ADR-004 · Come PICUS decide quali comuni sono limitrofi

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Catalogo territoriale della Campania](../architecture/catalogo-territoriale-campania.md) · [Regole per la ricerca dell’erogatore](../requirements/regole-funzionali.md#richiesta-e-accordo)

## Decisione

**Due comuni sono limitrofi se condividono un tratto di confine.** PICUS usa i confini
amministrativi ISTAT della Campania. Un solo punto di contatto, come quello tra Pompei e
Sant’Antonio Abate, non basta.

## Effetto sulla ricerca

Il Banco vede prima gli erogatori del comune della richiesta, poi quelli dei comuni limitrofi.
Il catalogo permette di verificare ogni abbinamento con la stessa regola. L’ordine indica la
vicinanza amministrativa e può quindi differire dall’ordine per tempo di viaggio.
