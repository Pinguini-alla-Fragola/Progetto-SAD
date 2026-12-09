# Tiene del dump di Photon (formato JSON 0.1.0) solo ciò che serve alla Campania: l'intestazione, i paesi,
# i luoghi nel riquadro che PICUS manda a Photon (13.6,39.9,15.9,41.6) e i luoghi amministrativi fino alla
# provincia, a cui rimandano le righe d'indirizzo degli altri.
def nel_riquadro: (.centroid // [0, 0]) as [$x, $y] | $x >= 13.6 and $x <= 15.9 and $y >= 39.9 and $y <= 41.6;
def amministrativo: (.rank_address // 99) <= 12 or ((.address_type // "") | IN("country", "state", "county"));
if .type == "Place"
then select(any(.content | if type == "array" then .[] else . end; nel_riquadro or amministrativo))
else .
end
