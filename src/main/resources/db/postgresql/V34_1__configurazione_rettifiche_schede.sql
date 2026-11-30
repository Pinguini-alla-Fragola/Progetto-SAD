alter table monitoraggio_configurazione
    drop constraint monitoraggio_configurazione_id_check,
    add constraint monitoraggio_configurazione_id_check check (id in (1, 2));
insert into monitoraggio_configurazione (id, correzioni_abilitate, scadenza_correzioni)
values (2, false, null);
