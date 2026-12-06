-- Registro delle operazioni (#373, #374): i comandi che cambiano dati o accessi, con esito, istante e indirizzo IP del
-- client. Contiene solo codici e identificativi, mai contenuti, email digitate, token o dati degli assistiti. Nessuna
-- chiave esterna verso gli account: la voce resta com'è anche se l'account cambia, e la scrittura a ogni comando non
-- blocca la riga dell'account. Le voci si eliminano solo alla fine del periodo di conservazione.
create table registro_operazioni (
    id bigint generated always as identity primary key,
    istante timestamp with time zone not null,
    operazione varchar(60) not null,
    esito varchar(20) not null,
    account_id uuid,
    ruolo varchar(20),
    indirizzo_ip varchar(45),
    risorsa varchar(64),
    constraint ck_registro_operazioni_operazione check (operazione ~ '^[A-Z][A-Z_]{1,59}$'),
    constraint ck_registro_operazioni_esito
        check (esito in ('RIUSCITA', 'NEGATA', 'NON_VALIDA', 'CONFLITTO', 'ERRORE')),
    constraint ck_registro_operazioni_ruolo check (ruolo in ('BANCO', 'OPT', 'OPERATORE'))
);

-- Il Banco legge dalla voce più recente, per periodo, per operazione o per account.
create index ix_registro_operazioni_istante on registro_operazioni (istante, id);
create index ix_registro_operazioni_operazione on registro_operazioni (operazione, istante, id);
create index ix_registro_operazioni_account on registro_operazioni (account_id, istante, id)
    where account_id is not null;

-- In sola aggiunta: nessuna voce si modifica, nemmeno per errore dall'applicazione.
create function registro_operazioni_immutabile() returns trigger
    language plpgsql as $$
begin
    raise exception 'Le voci del registro delle operazioni non si modificano';
end;
$$;

create trigger tr_registro_operazioni_immutabile
    before update on registro_operazioni
    for each row execute function registro_operazioni_immutabile();
