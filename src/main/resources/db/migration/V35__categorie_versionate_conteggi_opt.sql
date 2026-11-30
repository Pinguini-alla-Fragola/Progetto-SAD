alter table monitoraggio_versioni_categorie
    drop constraint chk_mon_ver_cat_tracciato;
alter table monitoraggio_versioni_categorie
    add constraint chk_mon_ver_cat_tracciato check (tracciato in ('TM-OP-01', 'TM-OPT-01'));

alter table monitoraggio_configurazioni_trimestre
    drop constraint chk_mon_conf_trim_tracciato;
alter table monitoraggio_configurazioni_trimestre
    add constraint chk_mon_conf_trim_tracciato check (tracciato in ('TM-OP-01', 'TM-OPT-01'));

insert into monitoraggio_versioni_categorie
    (id, tracciato, codice_versione, stato, descrizione, creata_il, pubblicata_il)
values ('00000000-0000-0000-0000-000000000002', 'TM-OPT-01', 'v0.1', 'LEGACY',
        'Categorie iniziali dei conteggi OPT', current_timestamp, current_timestamp);

insert into monitoraggio_voci_versione_categorie (versione_id, codice, descrizione, definizione, ordine)
select '00000000-0000-0000-0000-000000000002', c.codice, c.descrizione, c.descrizione,
       cast(row_number() over (order by c.codice) - 1 as integer)
from monitoraggio_categorie c
where c.attiva or exists (select 1 from monitoraggio_conteggi_opt t where t.voce = c.codice);

insert into monitoraggio_configurazioni_trimestre (tracciato, anno, trimestre, versione_id, assegnata_il)
select 'TM-OPT-01', t.anno, t.trimestre, '00000000-0000-0000-0000-000000000002', min(t.aggiornato_il)
from monitoraggio_conteggi_opt t group by t.anno, t.trimestre;
