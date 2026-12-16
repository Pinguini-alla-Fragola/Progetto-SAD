# ADR-009 · Invio automatico degli inviti dopo l’importazione delle OPT

- **Stato** Accettato
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#24](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/24) · [PR #202](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/202)

## Problema

Durante l’importazione di numerose OPT, l’invio delle email di attivazione può rallentare l’operazione o interrompersi a causa di problemi del servizio di posta.

## Decisione

PICUS registra gli account e i relativi inviti in **PostgreSQL** durante la stessa operazione. Le email vengono inviate successivamente in background.

Gli inviti in attesa rimangono disponibili anche dopo un riavvio dell’applicazione e possono essere elaborati nuovamente.

## Conseguenze

Il Banco può completare l’importazione senza attendere la consegna di tutte le email. Alcuni inviti potrebbero arrivare in un secondo momento.
