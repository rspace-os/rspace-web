#!/bin/bash -e
# Developed with funding from the Digital Research Alliance of Canada
# Adapted from irods/irods_demo irods_catalog_provider (BSD-3-Clause, see LICENSE.irods_demo).
# IRODS_CATALOG_DB_HOST names the PostgreSQL container that holds the ICAT database.
db() { PGPASSWORD=testpassword psql -h "$IRODS_CATALOG_DB_HOST" -U irods -d ICAT -XtAc "$1" 2>/dev/null; }
until db 'SELECT 1' | grep -qx 1; do sleep 1; done
if [ -e /unattended_install.json ]; then
  # Under Docker Desktop's Rosetta the server hangs when it forks the delay server, so the catalog
  # is made to name another host as its leader. These specs use no delayed rules.
  (
    for _ in $(seq 1 3000); do
      n=$(db "update r_grid_configuration set option_value='no-delay-server-host' where namespace='delay_server' and option_name='leader' and option_value<>'no-delay-server-host'; select count(*) from r_grid_configuration where namespace='delay_server' and option_name='leader' and option_value='no-delay-server-host'" | tail -1)
      [ "$n" = 1 ] && exit 0
      sleep 0.1
    done
  ) &
  sed -i "s/THE_HOSTNAME/${HOSTNAME}/g; s/THE_CATALOG_DB_HOST/${IRODS_CATALOG_DB_HOST}/g" /unattended_install.json
  python3 /var/lib/irods/scripts/setup_irods.py --json_configuration_file /unattended_install.json
  rm /unattended_install.json
  wait || true
fi
# Setup starts and stops the server once; the script waits for this line before it seeds.
echo "irods5: setup done"
cd /usr/sbin
exec su irods -c 'irodsServer --stdout'
