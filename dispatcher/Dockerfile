FROM httpd:2.4

RUN mkdir -p /var/cache/apache2/mod_cache_disk /tmp/mod_cache-lock \
    && chown -R www-data:www-data /var/cache/apache2/mod_cache_disk /tmp/mod_cache-lock

COPY dispatcher.conf /usr/local/apache2/conf/extra/dispatcher.conf
COPY invalidate-cache.sh /usr/local/apache2/cgi-bin/invalidate-cache.sh
COPY healthz /usr/local/apache2/htdocs/healthz

RUN chmod 755 /usr/local/apache2/cgi-bin/invalidate-cache.sh \
    && echo "Include conf/extra/dispatcher.conf" >> /usr/local/apache2/conf/httpd.conf
