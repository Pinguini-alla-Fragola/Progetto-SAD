# Tiene del dump di Photon (formato JSON 0.1.0) solo ciò che appartiene alla regione Campania, più l'intestazione,
# i dati dei paesi e i paesi stessi, a cui rimandano gli indirizzi. Un luogo appartiene alla Campania se il suo
# indirizzo ha lo stato Campania oppure, quando l'indirizzo non indica lo stato, se fra le sue righe d'indirizzo
# c'è la regione Campania. Il dump elenca ogni luogo prima di chi lo usa come indirizzo, quindi la regione arriva
# prima di province, comuni, vie e civici. Va eseguito con jq -n.
def elementi: .content | if type == "array" then .[] else . end;
def paese: (.rank_address // 99) <= 4 or .address_type == "country";
def regione_campania:
    ((.rank_address // 0) == 8 or .address_type == "state")
    and ((.country_code // "it") | ascii_downcase) == "it"
    and any((.name // {})[]; . == "Campania");
def stati_indirizzo:
    [(.address // {}) | to_entries[] | select(.key == "state" or (.key | startswith("state:")))
        | .value | if type == "array" then .[0] else . end];
def in_campania($regioni):
    stati_indirizzo as $stati
    | if ($stati | length) > 0
      then any($stati[]; . == "Campania")
      else any(.addresslines[]?; $regioni[.place_id | tostring] // false)
      end;

foreach inputs as $oggetto ({};
    if $oggetto.type == "Place"
    then reduce ($oggetto | elementi | select(regione_campania) | .place_id | tostring) as $id (.; .[$id] = true)
    else .
    end;
    . as $regioni
    | $oggetto
    | if .type == "Place"
      then select(any(elementi; paese or regione_campania or in_campania($regioni)))
      else .
      end)
