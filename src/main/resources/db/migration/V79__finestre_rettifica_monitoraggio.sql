-- Regole delle rettifiche in una sola tabella, una riga per tipo di scheda (SIMP-104). Prima stavano in due tabelle
-- singleton gemelle: monitoraggio_configurazione (OPT, da V24) e monitoraggio_rettifiche_schede (operatori, da V60).
-- Ogni riga conserva la propria revisione, così cambiare le regole di un tipo non fa scadere quelle dell'altro, e le
-- pagine già aperte non ricevono conflitti spuri.

create table monitoraggio_finestre_rettifica (
    tipo varchar(16) primary key,
    correzioni_abilitate boolean not null default false,
    scadenza_correzioni timestamp with time zone,
    versione_record bigint not null default 0,
    constraint ck_monitoraggio_finestre_rettifica_tipo check (tipo in ('OPERATORE', 'OPT'))
);

insert into monitoraggio_finestre_rettifica (tipo, correzioni_abilitate, scadenza_correzioni, versione_record)
select 'OPERATORE', correzioni_abilitate, scadenza_correzioni, versione_record
from monitoraggio_rettifiche_schede;

insert into monitoraggio_finestre_rettifica (tipo, correzioni_abilitate, scadenza_correzioni, versione_record)
select 'OPT', correzioni_abilitate, scadenza_correzioni, versione_record
from monitoraggio_configurazione;

-- Le righe uniche sono inserite da V24 e V60: se mancassero, la tabella nuova le ha comunque.
insert into monitoraggio_finestre_rettifica (tipo)
select tipo from (values ('OPERATORE'), ('OPT')) as tipi (tipo)
where not exists (select 1 from monitoraggio_finestre_rettifica f where f.tipo = tipi.tipo);

drop table monitoraggio_rettifiche_schede;
drop table monitoraggio_configurazione;
