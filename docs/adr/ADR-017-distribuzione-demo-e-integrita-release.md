# ADR-017 · Verificare il commit e approvare la pubblicazione della demo

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #392](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/392) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [Avvio locale e diagnostica](../../README.md#avvio-locale)

## Decisione

**Sul VPS si pubblica il commit che ha superato il collaudo ed è stato
approvato per la demo.** Un aggiornamento di `main` avvia la procedura.
La demo continua a servire la versione precedente finché il rilascio
è in attesa di approvazione.

1. Il [workflow della demo](../../.github/workflows/deploy-demo.yml) integra
   `main` in `ops/demo-vps`, il ramo con la configurazione del server. Registra
   l’identificativo del commit risultante.
2. GitHub Actions collauda quel commit, compresi Stato, Rendicontazione,
   JavaScript e gli script di rilascio.
3. Chi approva controlla che l’identificativo corrisponda ancora all’ultima
   revisione del ramo. L’ambiente `demo-vps` autorizza la pubblicazione
   del commit verificato.

## Come si verificano gli allegati dello sprint

Il [workflow di release](../../.github/workflows/release-sprint.yml) calcola
le impronte SHA-256 del JAR e del PDF. Controlla i file prima del caricamento
e poi confronta le impronte degli allegati su GitHub con quelle della build.
Le azioni esterne usano revisioni fissate per commit. Aggiornarle richiede
quindi una scelta esplicita della nuova revisione.
