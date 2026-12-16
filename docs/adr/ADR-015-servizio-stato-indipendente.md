# ADR-015 · Pubblicare lo stato da un servizio indipendente da PICUS

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #351](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/351) · [PR #356](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/356) · [PR #393](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/393) · [Pagina di stato](../pagina-stato-servizi.md)

## Decisione

**La pagina di stato deve restare consultabile anche quando la webapp si ferma.**
Per questo `picus-stato` è un’applicazione Spring Boot separata. Pubblica la
pagina e il riepilogo senza richiedere una sessione o il database di PICUS.
Su un volume proprio conserva lo storico di ciascun servizio, gli incidenti
e le manutenzioni.

## Cosa controlla

| Componente | Sonda nella [configurazione Compose](../../docker-compose.stato.yml) |
| --- | --- |
| Webapp | `/actuator/health` sulla webapp |
| Rendicontazione | `/actuator/rendicontazione` sulla webapp, che verifica il percorso locale o remoto in uso |
| Oscuramento | `/health` su RizzoPII. La sonda ha un indirizzo anche quando il profilo `oscuramento` è spento. |
| Posta | Controllo SMTP solo se è configurato `STATO_POSTA_URL` |

Chi avvia il [JAR autonomo](../../servizio-stato/src/main/resources/application.yml)
deve impostare `STATO_RENDICONTAZIONE_URL` sull’endpoint
`/actuator/rendicontazione` della webapp per distinguere un guasto del servizio
remoto. Senza questa impostazione la seconda sonda legge lo stesso
`/actuator/health` della prima.

## Limiti

Una rilevazione ormai scaduta e un giorno senza dati hanno indicazioni distinte.
Se il monitor e la webapp condividono la stessa VPS, un guasto dell’host può
rendere indisponibili entrambi.
