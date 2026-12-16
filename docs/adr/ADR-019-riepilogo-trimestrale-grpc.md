# ADR-019 · Comunicazione tramite gRPC per il riepilogo trimestrale

- **Stato** Scartato
- **Data** 7 dicembre 2026.
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [Riepilogo Banco #57](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/57) · [Stato per componente #295](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/295) · [Tracciato della scheda #363](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/363).

## Problema

Il team ha valutato come separare la consultazione dei riepiloghi trimestrali dall’applicazione principale.

## Alternativa considerata

La proposta prevedeva un servizio dedicato alla consultazione dei riepiloghi, raggiungibile attraverso **gRPC**. L’invio e la modifica delle schede sarebbero rimasti nell’applicazione principale.

## Motivazione della scelta

La soluzione avrebbe separato soltanto una parte delle funzionalità di rendicontazione.

Il team ha preferito affidare l’intera gestione delle schede a un servizio dedicato, utilizzando HTTP e RabbitMQ, come descritto nell’[ADR-014](ADR-014-rendicontazione-servizio-separato.md).
