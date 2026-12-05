# syntax=docker/dockerfile:1

FROM php:8.4-apache

RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/* \
    && docker-php-ext-install opcache
COPY --from=composer:2 /usr/bin/composer /usr/bin/composer

# PHP: productie-instellingen + OPcache (de code verandert nooit binnen een gebouwde image)
RUN mv "$PHP_INI_DIR/php.ini-production" "$PHP_INI_DIR/php.ini"
COPY <<'EOF' /usr/local/etc/php/conf.d/zz-app.ini
expose_php = Off
memory_limit = 256M
upload_max_filesize = 2M
post_max_size = 8M
realpath_cache_size = 4096K
realpath_cache_ttl = 600

opcache.enable = 1
opcache.memory_consumption = 128
opcache.interned_strings_buffer = 16
opcache.max_accelerated_files = 20000
opcache.validate_timestamps = 0
EOF

# Apache: versie verbergen, geen TRACE, geen verborgen bestanden, statische bestanden cachen (+ gzip via mod_deflate)
# "zz-" zodat deze configuratie na security.conf van Debian geladen wordt (die zet ServerTokens anders terug)
COPY <<'EOF' /etc/apache2/conf-available/zz-app.conf
ServerName localhost
ServerTokens Prod
ServerSignature Off
TraceEnable Off

# Verborgen bestanden (.env, .git, .htaccess...) worden nooit getoond, behalve .well-known
<LocationMatch "/\.(?!well-known/)">
    Require all denied
</LocationMatch>

<IfModule mod_headers.c>
    Header set X-Content-Type-Options "nosniff"

    # Statische bestanden (logo, favicon): een week in de browser en bij Cloudflare
    <FilesMatch "\.(?i:ico|png|jpe?g|gif|webp|avif|svg|css|js|woff2?)$">
        Header set Cache-Control "public, max-age=604800"
    </FilesMatch>
</IfModule>
EOF

RUN a2enmod rewrite headers deflate \
    && a2enconf zz-app \
    && sed -i 's#/var/www/html#/var/www/html/public#g' /etc/apache2/sites-available/000-default.conf \
    && sed -i '/<Directory \/var\/www\/>/,/<\/Directory>/ s/AllowOverride None/AllowOverride All/' /etc/apache2/apache2.conf \
    && sed -i '/<Directory \/var\/www\/>/,/<\/Directory>/ s/Options Indexes FollowSymLinks/Options FollowSymLinks/' /etc/apache2/apache2.conf

# Bij het starten: de caches van Laravel (config, routes, views) opbouwen met de env van de container, dan Apache starten.
# Niet tijdens de build: dan zou de cache de waarden van de build bevatten in plaats van die van de server.
COPY --chmod=755 <<'EOF' /usr/local/bin/app-entrypoint
#!/bin/sh
set -e

cd /var/www/html
mkdir -p storage/framework/cache/data storage/framework/sessions storage/framework/views storage/logs
php artisan optimize
chown -R www-data:www-data storage bootstrap/cache

exec docker-php-entrypoint "$@"
EOF

WORKDIR /var/www/html

COPY composer.json composer.lock ./
RUN composer install --no-dev --no-scripts --no-autoloader --no-interaction --prefer-dist

COPY . .
RUN mkdir -p storage/framework/cache/data storage/framework/sessions storage/framework/views storage/logs bootstrap/cache \
    && composer dump-autoload --optimize --no-dev \
    && chown -R www-data:www-data storage bootstrap/cache

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -fsS -o /dev/null http://localhost/up || exit 1

ENTRYPOINT ["app-entrypoint"]
CMD ["apache2-foreground"]
