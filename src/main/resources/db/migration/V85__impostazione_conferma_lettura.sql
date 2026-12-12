-- Come OPT e operatori confermano di aver letto una comunicazione del Banco: appena la aprono (scelta predefinita) o,
-- se il Banco sceglie la conferma esplicita, con il pulsante «Confermo la lettura». Una sola riga; la revisione impedisce
-- di sovrascrivere in silenzio la scelta di un altro utente del Banco, istante e autore dell'ultima modifica restano per
-- il controllo.
create table comunicazioni_impostazione_lettura (
    id smallint primary key,
    conferma_all_apertura boolean not null default true,
    versione_record bigint not null default 0,
    aggiornata_il timestamp with time zone,
    aggiornata_da uuid,
    constraint ck_comunicazioni_impostazione_lettura_riga check (id = 1),
    constraint fk_comunicazioni_impostazione_lettura_autore foreign key (aggiornata_da)
        references utenze_account (id) on delete set null
);

insert into comunicazioni_impostazione_lettura (id) values (1);
