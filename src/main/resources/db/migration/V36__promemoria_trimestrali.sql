alter table comunicazioni add column tipo varchar(32) not null default 'LIBERA'
    check (tipo in ('LIBERA', 'PROMEMORIA_SCHEDE', 'PROMEMORIA_CONTEGGI'));
alter table comunicazioni add column anno integer check (anno > 0);
alter table comunicazioni add column trimestre integer check (trimestre between 1 and 4);
alter table comunicazioni add column scadenza date;

update comunicazioni set tipo = 'PROMEMORIA_SCHEDE'
where lower(titolo) like 'promemoria scheda trimestrale%';
update comunicazioni set tipo = 'PROMEMORIA_CONTEGGI'
where lower(titolo) like 'promemoria conteggi trimestrali%';

create index comunicazioni_tipo_invio_idx on comunicazioni (tipo, inviata_il);
