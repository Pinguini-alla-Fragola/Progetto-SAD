# ADR-016 · Uniformare i contratti HTTP e interrogare gli elenchi sul server

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) · [PR #337](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/337) · [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)

## Decisione

**È il server a cercare e ordinare i risultati prima di dividerli in pagine.**
Nella rubrica e negli elenchi delle richieste, i filtri si applicano a tutti
i dati visibili all’account. Il browser riceve solo la pagina richiesta.

Le API di scrittura descrivono i campi ammessi con oggetti tipizzati (DTO).
I moduli usano lo stesso lettore JSON e restituiscono gli errori nello stesso
formato. Se il corpo contiene due volte la stessa chiave, il server respinge
la richiesta per evitare interpretazioni diverse del valore.

## Effetti per chi consulta un elenco

Una ricerca trova anche i risultati che prima si trovavano su altre pagine.
La quantità di dati trasferiti dipende dalla dimensione della pagina.
Cambiare filtro o pagina richiede una nuova lettura. Per evitare che due
risultati a pari merito si scambino di posto fra le letture, ogni query deve
avere un ordinamento stabile.
