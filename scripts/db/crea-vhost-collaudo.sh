#!/bin/sh
# Crea nel broker il vhost di collaudo, con code ed exchange separati da quelli in uso: la seconda webapp e il servizio
# di prova, che lavorano su una copia dei database, non consumano né pubblicano gli eventi della demo.
# Uso, dalla radice del repository e con picus-broker avviato:
#   scripts/db/crea-vhost-collaudo.sh [vhost]
# Il vhost predefinito è collaudo; i componenti di prova usano amqp://UTENTE:PASSWORD@picus-broker:5672/collaudo.
# PICUS_COMPOSE è il comando Compose dello stack, come per backup.sh (sul VPS demo /opt/picus-demo/compose).
# Rieseguirlo non cambia nulla: il vhost si crea solo se manca e i permessi si riscrivono uguali.
set -eu

compose=${PICUS_COMPOSE:-docker compose}
vhost=${1:-collaudo}
case $vhost in
    '' | *[!a-z0-9_-]*) echo "Nome del vhost non valido: $vhost" >&2; exit 1 ;;
esac

# L'utente è quello con cui il broker è stato avviato, letto dal container: nessuna password passa da qui.
utente=$($compose exec -T picus-broker sh -c 'printf %s "$RABBITMQ_DEFAULT_USER"')
if [ -z "$utente" ]; then
    echo "picus-broker non ha RABBITMQ_DEFAULT_USER: avvia il broker con docker-compose.yml." >&2
    exit 1
fi

if $compose exec -T picus-broker rabbitmqctl -q list_vhosts name | grep -qx "$vhost"; then
    echo "Vhost $vhost già presente."
else
    $compose exec -T picus-broker rabbitmqctl -q add_vhost "$vhost"
    echo "Vhost $vhost creato."
fi
$compose exec -T picus-broker rabbitmqctl -q set_permissions -p "$vhost" "$utente" '.*' '.*' '.*'
echo "Permessi di $utente sul vhost $vhost impostati."
