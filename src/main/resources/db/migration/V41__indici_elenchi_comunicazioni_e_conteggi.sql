-- La pagina delle comunicazioni inviate ordina per istante di invio e identificativo (#55): l'indice evita di
-- ordinare tutta la tabella. La chiave esterna sul mittente non aveva un indice.
create index comunicazioni_inviata_il_idx on comunicazioni (inviata_il desc, id);
create index comunicazioni_mittente_idx on comunicazioni (mittente_id);

-- L'indice per OPT e periodo di V24 è un prefisso del vincolo di unicità e costava a ogni scrittura (#43).
-- Le letture del Banco e delle versioni filtrano per periodo senza OPT.
drop index if exists idx_monitoraggio_conteggi_opt_periodo;
create index idx_monitoraggio_conteggi_opt_anno_trim_voce on monitoraggio_conteggi_opt (anno, trimestre, voce);
