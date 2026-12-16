# ADR-009 · Spedire gli inviti dopo l’importazione delle OPT

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#24](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/24) · [PR #202](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/202)

## Decisione

**PICUS salva gli account e gli inviti insieme, poi spedisce le email in background.** Così il
Banco può importare le OPT anche quando il server di posta è lento o indisponibile.

1. Il Banco controlla l’[anteprima del CSV](../requirements/regole-accessi.md) e conferma
   l’importazione.
2. PICUS registra i nuovi account e accoda gli inviti nella stessa transazione PostgreSQL. Se la
   transazione fallisce, nessun invito parte.
3. Dopo il commit, PICUS avvia la spedizione. Il Banco può già vedere il report delle righe
   importate e scartate mentre le email sono ancora in coda.

## Se la posta non risponde

La coda rimane disponibile dopo un riavvio. Per impostazione predefinita PICUS controlla ogni 60
secondi gli inviti in attesa, fino a cinque tentativi di consegna per invito. Un errore di
spedizione lascia intatti gli account creati.

Anche gli avvisi email del Banco hanno una coda persistente. PICUS li salva insieme alla
comunicazione, avvia la consegna dopo il commit e riprova periodicamente in caso di errore.
[PR #343](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/343) ·
[PR #452](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/452)
