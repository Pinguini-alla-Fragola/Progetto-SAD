-- Un assistente ha un solo collegamento per account (ADR-022): un nuovo consenso dello stesso client, per esempio
-- quello che aggiunge le azioni, prende il posto dei precedenti. Qui si chiudono i doppioni già salvati, tenendo per
-- ogni account e client il collegamento più recente.
update agenti_collegamenti vecchio
set revocato_il = now(), refresh_impronta = null, refresh_precedente = null
where vecchio.revocato_il is null
  and exists (select 1 from agenti_collegamenti nuovo
              where nuovo.account_id = vecchio.account_id
                and nuovo.client_id = vecchio.client_id
                and nuovo.revocato_il is null
                and (nuovo.creato_il, nuovo.id) > (vecchio.creato_il, vecchio.id));

-- Garanzia nel database: al più un collegamento non revocato per account e client. L'impronta MD5 tiene corta la
-- chiave anche con indirizzi di client lunghi. Le sostituzioni contemporanee si mettono in fila con un blocco
-- (ArchivioAssistentiJdbc.revocaDelClient), così questo vincolo non scatta nel funzionamento normale.
create unique index uk_agenti_collegamenti_aperto on agenti_collegamenti (account_id, md5(client_id))
    where revocato_il is null;
