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
