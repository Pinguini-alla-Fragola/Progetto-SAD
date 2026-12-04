-- Storico dei cambi di stato delle richieste (Q-21): chi, quando, da quale stato a quale.
-- Dell'autore restano solo account e ruolo. Il motivo di un annullamento resta in
-- richieste.motivo_annullamento, l'unico cambio di stato che ne ha uno.
-- L'annullamento automatico dopo la revoca dell'erogatore non ha autore.
create table richieste_transizioni (
    id uuid not null,
    richiesta_id uuid not null,
    stato_da varchar(20),
    stato_a varchar(20) not null,
    attore_id uuid,
    ruolo_attore varchar(20),
    avvenuta_il timestamp with time zone not null,
    constraint pk_richieste_transizioni primary key (id),
    constraint fk_richieste_transizioni_richiesta foreign key (richiesta_id) references richieste (id),
    constraint fk_richieste_transizioni_attore foreign key (attore_id) references utenze_account (id),
    constraint ck_richieste_transizioni_stato_da check (stato_da in (
        'CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE', 'CONFERMATA', 'RIFIUTATA', 'ANNULLATA')),
    constraint ck_richieste_transizioni_stato_a check (stato_a in (
        'CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE', 'CONFERMATA', 'RIFIUTATA', 'ANNULLATA')),
    constraint ck_richieste_transizioni_invio check ((stato_da is null) = (stato_a = 'CREATA')),
    constraint ck_richieste_transizioni_ruolo_attore check (ruolo_attore in ('BANCO', 'OPT', 'OPERATORE')),
    constraint ck_richieste_transizioni_autore check ((attore_id is null) = (ruolo_attore is null))
);

create index ix_richieste_transizioni_richiesta
    on richieste_transizioni (richiesta_id, avvenuta_il, id);

-- Delle pratiche già presenti si conosce solo l'invio.
insert into richieste_transizioni (id, richiesta_id, stato_da, stato_a, attore_id, ruolo_attore, avvenuta_il)
select gen_random_uuid(), r.id, null, 'CREATA', r.titolare_id, 'OPT', r.inviata_il
from richieste r;
