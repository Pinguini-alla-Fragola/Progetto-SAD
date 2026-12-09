# ADR-017 · Verificare il commit e approvare la pubblicazione della demo

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #392](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/392) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [Avvio locale e diagnostica](../../README.md#avvio-locale)

## Problema

Il team deve sapere quale versione pubblica sul VPS. Un merge su main può innescare il lavoro mentre la pubblicazione della demo richiede un controllo umano. Anche gli allegati distribuiti con una release di sprint devono corrispondere ai file della build.

## Decisione

GitHub Actions allinea il ramo della demo a main e verifica il commit risultante. La pubblicazione sul VPS passa dall’approvazione dell’ambiente demo. Per le release di sprint il workflow produce e verifica le impronte SHA-256 degli allegati. Le azioni della pipeline sono vincolate al commit selezionato.

## Conseguenze

La demo può rimanere alla versione precedente fino all’approvazione. Le impronte consentono di confrontare gli allegati con la build. Aggiornare un’azione richiede di scegliere esplicitamente la nuova revisione.
