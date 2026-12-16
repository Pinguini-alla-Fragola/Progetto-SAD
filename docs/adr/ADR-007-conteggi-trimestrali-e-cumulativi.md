# ADR-007 · Dai conteggi per misura alla scheda trimestrale

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#43](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/43) · [#69](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/69) · [#175](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/175)

## Decisione proposta il 3 dicembre

**Chiedere alla OPT i dati una volta sola.** Inserire anche il totale di più trimestri avrebbe
duplicato il lavoro e potuto produrre risultati discordanti.

La proposta prevedeva un valore per OPT, trimestre, misura e voce. PICUS avrebbe calcolato il
cumulativo sommando la stessa voce nei trimestri selezionati. Un invio ripetuto avrebbe contato
una sola volta.

## Modello in uso dalla migrazione V71

La
[migrazione V71](../../src/main/resources/db/migration/V71__schede_trimestrali_modello_committente.sql)
ha sostituito i conteggi per misura con una scheda per account e trimestre. La OPT invia i 13
conteggi obbligatori. L’operatore aggiunge i dati personali e contrattuali, le ore per figura
professionale e il costo orario.

Il
[Banco consulta un trimestre alla volta](../requirements/regole-funzionali.md#comunicazioni-e-monitoraggio).
Per ogni voce vede i totali delle OPT, quelli degli operatori e il totale complessivo. Una
rettifica sostituisce il dato precedente.

Uno zero dichiarato è valido. Un campo vuoto blocca l’invio. Le voci «di cui» possono
sovrapporsi, quindi sommarle potrebbe contare più volte la stessa persona.
