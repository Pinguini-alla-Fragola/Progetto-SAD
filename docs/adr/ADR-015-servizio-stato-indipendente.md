# ADR-015 · Pubblicare lo stato da un servizio indipendente da PICUS

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #351](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/351) · [PR #356](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/356) · [PR #393](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/393) · [Pagina di stato](../pagina-stato-servizi.md)

## Problema

Utenti e team devono poter distinguere un guasto della piattaforma da un problema limitato alla posta o all’oscuramento. Ospitare la pagina nella webapp renderebbe indisponibile anche l’informazione sul guasto quando la webapp si ferma.

## Decisione

Un’applicazione Spring Boot separata pubblica la pagina e il riepilogo pubblico. Interroga gli endpoint HTTP di salute, tra cui Spring Boot Actuator per la webapp, e il servizio di posta con una sonda SMTP quando configurata. Conserva su un proprio volume lo storico per servizio, gli incidenti e le manutenzioni.

## Conseguenze

La consultazione è pubblica e indipendente dalla sessione e dal database di PICUS. Le rilevazioni scadute e i giorni senza dati restano distinguibili. Un guasto condiviso dell’host può colpire anche il monitor se i due processi sono installati sullo stesso VPS.
