-- Estende il ciclo bozze/pubblicazione per trimestre (#246, #41) al tracciato TM-OPT-01 (#172),
-- mantenendo cicli indipendenti rispetto a TM-OP-01 e conservando tutti i conteggi storici.

alter table monitoraggio_versioni_categorie
drop constraint chk_mon_ver_cat_tracciato;

alter table monitoraggio_versioni_categorie
    add constraint chk_mon_ver_cat_tracciato check (tracciato in ('TM-OP-01', 'TM-OPT-01'));

alter table monitoraggio_configurazioni_trimestre
drop constraint chk_mon_conf_trim_tracciato;

alter table monitoraggio_configurazioni_trimestre
    add constraint chk_mon_conf_trim_tracciato check (tracciato in ('TM-OP-01', 'TM-OPT-01'));

-- Versione iniziale LEGACY v0.1 per TM-OPT-01 popolata dalle categorie storiche V24.
insert into monitoraggio_versioni_categorie (
    id, tracciato, codice_versione, stato, descrizione, creata_il, pubblicata_il, versione_record
) values (
             cast('00000000-0000-0000-0000-000000000002' as uuid),
             'TM-OPT-01',
             'v0.1',
             'LEGACY',
             'Tracciato iniziale TM-OPT-01 v0.1',
             current_timestamp,
             current_timestamp,
             0
         );

insert into monitoraggio_voci_versione_categorie (versione_id, codice, descrizione, definizione, ordine)
select cast('00000000-0000-0000-0000-000000000002' as uuid),
       c.codice,
       c.descrizione,
       c.descrizione,
       row_number() over (order by c.codice) - 1
from monitoraggio_categorie c;

-- Collega eventuali trimestri gia' rendicontati prima della migrazione alla versione LEGACY v0.1,
-- preservando integralmente i conteggi storici.
insert into monitoraggio_configurazioni_trimestre (tracciato, anno, trimestre, versione_id, assegnata_il)
select 'TM-OPT-01', o.anno, o.trimestre,
       cast('00000000-0000-0000-0000-000000000002' as uuid),
       min(o.aggiornato_il)
from monitoraggio_conteggi_opt o
group by o.anno, o.trimestre;

-- Sgancia monitoraggio_conteggi_opt dalla tabella statica V24 affinche' i conteggi storici
-- sopravvivano anche quando il Banco crea/pubblica nuove categorie TM-OPT-01 per trimestri futuri.
alter table monitoraggio_conteggi_opt
drop constraint if exists monitoraggio_conteggi_opt_voce_fkey;

alter table monitoraggio_conteggi_opt
    add constraint chk_mon_conteggi_opt_voce check (
        length(voce) between 1 and 64
            and regexp_like(voce, '^[A-Za-z0-9]')
            and not regexp_like(voce, '[^A-Za-z0-9_.-]')
        );
