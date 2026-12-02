# ADR-007 — Inserire i conteggi una volta e calcolare il cumulativo

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#43](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/43) · [#69](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/69) · [#175](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/175)

## Problema

Chiedere alle OPT sia i conteggi trimestrali sia il totale del periodo duplicherebbe il lavoro e potrebbe produrre cifre discordanti.

## Decisione

PICUS salva un valore per OPT, trimestre, misura e voce. Il cumulativo somma i valori della stessa voce nei trimestri selezionati. Un invio ripetuto conta una sola volta.

## Conseguenze

Le viste trimestrale e cumulativa partono dagli stessi dati. Le categorie sovrapponibili restano distinte e uno zero dichiarato si distingue da una voce lasciata vuota.
