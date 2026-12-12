-- Come si legge il testo di una comunicazione. Con la barra di formattazione il Banco scrive Markdown; le
-- comunicazioni già inviate e i promemoria preparati dalla pagina restano testo semplice, anche quando contengono
-- segni come «1.» o «[Turno]: 15:00». Il formato si registra all'invio e non si deduce dal testo né dalla data.
-- Il valore predefinito resta TESTO: ciò che non arriva dalla barra si legge come testo semplice.

alter table comunicazioni
    add column formato_testo varchar(10) not null default 'TESTO';

alter table comunicazioni
    add constraint chk_comunicazioni_formato_testo check (formato_testo in ('TESTO', 'MARKDOWN'));
