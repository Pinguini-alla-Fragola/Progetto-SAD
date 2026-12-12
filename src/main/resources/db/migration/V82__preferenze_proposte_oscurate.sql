-- Le preferenze di una proposta di appuntamento si salvano oscurate, come la descrizione e il motivo
-- dell'annullamento: i segnaposto come [Persona 1] possono allungare il testo oltre i 500 caratteri scritti, che
-- restano il limite controllato dall'applicazione.
alter table richieste_proposte alter column preferenze type text;
