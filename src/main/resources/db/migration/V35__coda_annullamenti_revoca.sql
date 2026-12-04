-- Erogatori revocati le cui pratiche assegnate restano da annullare (#67).
-- La riga nasce nella transazione della revoca e sparisce con l'annullamento confermato,
-- così un primo tentativo fallito viene ripreso.
create table richieste_annullamenti_revoca (
    erogatore_id uuid not null,
    disponibile_dal timestamp with time zone not null default current_timestamp,
    tentativi integer not null default 0,
    constraint pk_richieste_annullamenti_revoca primary key (erogatore_id),
    constraint ck_richieste_annullamenti_revoca_tentativi check (tentativi >= 0)
);

create index ix_richieste_annullamenti_revoca_disponibile_dal
    on richieste_annullamenti_revoca (disponibile_dal, erogatore_id);

-- Prima di V35 la revoca non annullava le pratiche assegnate e ripeterla non è ammesso:
-- gli erogatori già revocati con pratiche In programmazione o Confermate entrano subito in coda,
-- così la ripresa le annulla come per una revoca nuova.
insert into richieste_annullamenti_revoca (erogatore_id)
select distinct r.erogatore_id
  from richieste r
  join utenze_account a on a.id = r.erogatore_id
 where a.stato = 'REVOCATO'
   and r.stato in ('IN_PROGRAMMAZIONE', 'CONFERMATA')
on conflict (erogatore_id) do nothing;
