# ADR-017 · Distribuzione controllata dell’applicazione

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #392](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/392) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [Avvio locale e diagnostica](../../README.md#avvio-locale) · [Distribuzione della demo](../../.github/workflows/deploy-demo.yml) · [Rilascio dello sprint](../../.github/workflows/release-sprint.yml)

## Problema

Durante la pubblicazione di una nuova versione è necessario garantire che il software distribuito corrisponda a quello effettivamente verificato dal team.

## Decisione

PICUS utilizza **GitHub Actions** per automatizzare la preparazione e il collaudo delle versioni destinate all’ambiente dimostrativo.

La pubblicazione sul server avviene dopo il superamento delle verifiche e l’approvazione del rilascio. **Docker Compose** gestisce l’avvio dei componenti dell’applicazione.

## Conseguenze

Il team può identificare la versione pubblicata e ricostruire le verifiche effettuate. La distribuzione richiede il completamento dei controlli e un’approvazione esplicita.
