#!/bin/sh
# Da eseguire SUL SERVER durante un test: CPU e memoria di ogni container e connessioni a PostgreSQL, ogni 5 s.
# Uso: ./monitora.sh > risorse.csv   (Ctrl+C per fermare)
echo "istante,container,cpu,memoria,rete,disco,processi"
db=$(docker ps -qf name=picus-db | head -n 1)
while :; do
  ora=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  docker stats --no-stream --format "{{.Name}},{{.CPUPerc}},{{.MemUsage}},{{.NetIO}},{{.BlockIO}},{{.PIDs}}" |
    sed "s/^/$ora,/"
  # Righe "pg,stato=numero": se "active" resta intorno a 10 il collo di bottiglia è il pool del database.
  [ -n "$db" ] && docker exec "$db" psql -U picus -d picus -At -F= -c \
    "select coalesce(state,'?'), count(*) from pg_stat_activity where datname in ('picus','rendicontazione') group by 1" |
    sed "s/^/$ora,pg,/"
  sleep 5
done
