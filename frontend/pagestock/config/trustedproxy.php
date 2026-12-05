<?php

/*
|--------------------------------------------------------------------------
| Trusted proxies
|--------------------------------------------------------------------------
|
| Alleen requests van deze adressen mogen de headers X-Forwarded-For en
| X-Forwarded-Proto zetten (echte IP van de bezoeker, https). De private
| netwerken zijn het Docker-netwerk (cloudflared) en de server zelf; de
| publieke zijn die van Cloudflare (https://www.cloudflare.com/ips).
| Komt een request van een ander adres, dan worden die headers genegeerd:
| zo kan niemand zijn IP vervalsen om de rate limiting te omzeilen.
|
| Overschrijfbaar met TRUSTED_PROXIES (lijst gescheiden door komma's).
|
*/

$privateNetworks = [
    '127.0.0.0/8',
    '10.0.0.0/8',
    '172.16.0.0/12',
    '192.168.0.0/16',
    '::1/128',
    'fc00::/7',
];

$cloudflareNetworks = [
    '173.245.48.0/20',
    '103.21.244.0/22',
    '103.22.200.0/22',
    '103.31.4.0/22',
    '141.101.64.0/18',
    '108.162.192.0/18',
    '190.93.240.0/20',
    '188.114.96.0/20',
    '197.234.240.0/22',
    '198.41.128.0/17',
    '162.158.0.0/15',
    '104.16.0.0/13',
    '104.24.0.0/14',
    '172.64.0.0/13',
    '131.0.72.0/22',
    '2400:cb00::/32',
    '2606:4700::/32',
    '2803:f800::/32',
    '2405:b500::/32',
    '2405:8100::/32',
    '2a06:98c0::/29',
    '2c0f:f248::/32',
];

return [

    'proxies' => env('TRUSTED_PROXIES') ?: [...$privateNetworks, ...$cloudflareNetworks],

];
