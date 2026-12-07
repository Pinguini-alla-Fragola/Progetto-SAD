-- Proposte di appuntamento tra Banco ed erogatore assegnato prima della conferma dell'accordo (#398, #399).
-- Ogni nuova proposta sostituisce quella corrente, che resta nello storico come superata: una sola proposta per
-- richiesta non è superata. L'assenso dell'altra parte non cambia lo stato della richiesta.
create table richieste_proposte (
    id uuid not null,
    richiesta_id uuid not null,
    numero integer not null,
    autore varchar(20) not null,
    autore_id uuid not null,
    modalita varchar(20) not null,
    data_ora timestamp with time zone not null,
    luogo varchar(500),
    preferenze varchar(500),
    proposta_il timestamp with time zone not null,
    accettata_il timestamp with time zone,
    accettata_da uuid,
    superata_il timestamp with time zone,
    constraint pk_richieste_proposte primary key (id),
    constraint fk_richieste_proposte_richiesta foreign key (richiesta_id) references richieste (id),
    constraint fk_richieste_proposte_autore foreign key (autore_id) references utenze_account (id),
    constraint fk_richieste_proposte_accettata_da foreign key (accettata_da) references utenze_account (id),
    constraint uk_richieste_proposte_numero unique (richiesta_id, numero),
    constraint ck_richieste_proposte_numero check (numero >= 1),
    constraint ck_richieste_proposte_autore check (autore in ('BANCO', 'EROGATORE')),
    constraint ck_richieste_proposte_modalita check (modalita in ('IN_PRESENZA', 'A_DISTANZA')),
    constraint ck_richieste_proposte_luogo check ((modalita = 'IN_PRESENZA') = (luogo is not null)),
    constraint ck_richieste_proposte_assenso check ((accettata_il is null) = (accettata_da is null))
);

-- Una sola proposta corrente per richiesta, anche se due risposte arrivassero senza il lock della richiesta.
create unique index uk_richieste_proposte_corrente
    on richieste_proposte (richiesta_id)
    where superata_il is null;
