-- Figure professionali delle schede degli operatori, decise dal Banco nelle impostazioni. Prima erano le tre fisse del
-- modello del committente e ogni scheda ne dichiarava una; ora l'operatore aggiunge una o più figure, ciascuna con le
-- sue ore, e le ore del trimestre sono la loro somma. Le tre del modello restano le prime e si possono rinominare,
-- disattivare ed eliminare come le altre. Una figura usata in una scheda non si elimina: si disattiva, e resta nelle
-- schede che la dichiarano e nei totali.

create table monitoraggio_figure (
    id uuid primary key,
    nome varchar(80) not null,
    -- Due nomi che differiscono solo per maiuscole sono la stessa figura.
    nome_confronto varchar(80) generated always as (lower(nome)) stored,
    posizione integer not null,
    attiva boolean not null,
    constraint ck_monitoraggio_figure_nome check (nome = btrim(nome) and nome <> ''),
    constraint ck_monitoraggio_figure_posizione check (posizione >= 1),
    -- Verificati alla fine della transazione: un salvataggio può scambiare due nomi o due posizioni.
    constraint uk_monitoraggio_figure_nome unique (nome_confronto) deferrable initially deferred,
    constraint uk_monitoraggio_figure_posizione unique (posizione) deferrable initially deferred
);

-- Revisione dell'elenco: il Banco lo salva tutto insieme e chi ha letto un elenco superato riceve un conflitto. La
-- riga si blocca anche mentre una scheda si salva, così una figura non sparisce fra la scelta e il salvataggio.
create table monitoraggio_elenco_figure (
    id smallint primary key,
    versione_record bigint not null default 0,
    constraint ck_monitoraggio_elenco_figure_unico check (id = 1)
);

insert into monitoraggio_elenco_figure (id) values (1);

-- Identificativi fissi: sono gli stessi nel servizio di rendicontazione, che ripete questo elenco.
insert into monitoraggio_figure (id, nome, posizione, attiva) values
    ('6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001', 'Assistente sociale', 1, true),
    ('6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002', 'Psicologo', 2, true),
    ('6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003', 'Mediatore socio culturale', 3, true);

create table monitoraggio_schede_figure (
    scheda_id uuid not null,
    figura_id uuid not null,
    ore numeric(6, 2) not null,
    constraint pk_monitoraggio_schede_figure primary key (scheda_id, figura_id),
    constraint fk_monitoraggio_schede_figure_scheda foreign key (scheda_id) references monitoraggio_schede (id) on delete cascade,
    -- Senza cascata: una figura usata non si elimina.
    constraint fk_monitoraggio_schede_figure_figura foreign key (figura_id) references monitoraggio_figure (id),
    constraint ck_monitoraggio_schede_figure_ore check (ore between 0 and 2208)
);

-- Quante schede usano una figura, per sapere se si può eliminare.
create index ix_monitoraggio_schede_figure_figura on monitoraggio_schede_figure (figura_id);

-- Ogni scheda già inviata da un operatore dichiara la sua figura con tutte le ore del trimestre.
insert into monitoraggio_schede_figure (scheda_id, figura_id, ore)
select scheda.id, figura.id, scheda.ore
from monitoraggio_schede scheda
join (values
        ('ASSISTENTE_SOCIALE', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001'::uuid),
        ('PSICOLOGO', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002'::uuid),
        ('MEDIATORE_SOCIO_CULTURALE', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003'::uuid)
    ) as figura (tipologia, id) on figura.tipologia = scheda.tipologia_operatore
where scheda.tipo = 'OPERATORE';

alter table monitoraggio_schede drop constraint ck_monitoraggio_schede_tipo;
alter table monitoraggio_schede drop constraint ck_monitoraggio_schede_inquadramento;
alter table monitoraggio_schede drop column tipologia_operatore;

-- Gli stessi vincoli di V71, senza la tipologia: le ore restano sulla scheda come somma delle sue figure.
alter table monitoraggio_schede add constraint ck_monitoraggio_schede_tipo check (
    (tipo = 'OPT' and nome is null and cognome is null and codice_fiscale is null and luogo_nascita is null
        and data_nascita is null and tipologia_contratto is null and livello is null and costo_orario is null
        and ore is null)
    or (tipo = 'OPERATORE' and nome is not null and cognome is not null and codice_fiscale is not null
        and luogo_nascita is not null and data_nascita is not null and tipologia_contratto is not null
        and costo_orario is not null and ore is not null));

alter table monitoraggio_schede add constraint ck_monitoraggio_schede_inquadramento check (
    tipologia_contratto in ('FULL_TIME_INDETERMINATO', 'PART_TIME_INDETERMINATO', 'FULL_TIME_DETERMINATO',
        'PART_TIME_DETERMINATO', 'CO_CO_CO', 'PRESTAZIONE_OPERA', 'PRESTAZIONE_OCCASIONALE')
    and livello in ('C3', 'D1', 'D2', 'D3', 'E1', 'E2')
    and costo_orario >= 0 and ore >= 0);
