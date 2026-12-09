# ADR-009: Spedire gli inviti dopo l’importazione delle OPT

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#24](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/24) · [PR #202](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/202)

## Problema

Un CSV può contenere molte OPT. Se il server di posta è lento o indisponibile, l’importazione deve comunque poter salvare gli account.

## Decisione

PICUS salva insieme in PostgreSQL gli account e la coda degli inviti da spedire. Un processo in background parte al commit del salvataggio e spedisce gli inviti; un controllo ogni 60 secondi riprova quelli non riusciti, fino a un limite.

## Conseguenze

La coda resta disponibile anche dopo un riavvio. La spedizione può completarsi dopo l’importazione.

## Inviti e avvisi email

Anche gli avvisi email del Banco entrano in una coda persistente nella transazione che registra la comunicazione. Un evento dopo il commit risveglia il lavoro di spedizione. Per entrambe le code rimane una verifica periodica per i ritentativi e per il lavoro rimasto dopo un riavvio. Un rollback non genera un invio e un errore del server di posta non annulla la comunicazione già registrata. [PR #343](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/343) · [PR #452](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/452)
