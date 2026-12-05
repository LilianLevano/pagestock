<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Middleware die beveiligingsheaders toevoegt aan elke webpagina.
 *
 * De Content Security Policy laat alleen toe wat de layouts echt laden: Tailwind via
 * cdn.tailwindcss.com (dat zelf <style>-tags toevoegt) en de optionele Web Analytics van
 * Cloudflare. 'unsafe-inline' in script-src is nodig voor de onsubmit="return confirm(...)"
 * op de verwijderknoppen.
 */
class SecurityHeaders
{
    /**
     * @var array<string, list<string>>
     */
    private const array CONTENT_SECURITY_POLICY = [
        'default-src' => ["'self'"],
        'script-src' => ["'self'", "'unsafe-inline'", 'https://cdn.tailwindcss.com', 'https://static.cloudflareinsights.com'],
        'style-src' => ["'self'", "'unsafe-inline'"],
        'img-src' => ["'self'", 'data:'],
        'font-src' => ["'self'", 'data:'],
        'connect-src' => ["'self'", 'https://cloudflareinsights.com'],
        'frame-ancestors' => ["'self'"],
        'form-action' => ["'self'"],
        'base-uri' => ["'self'"],
        'object-src' => ["'none'"],
    ];

    /**
     * Voegt de beveiligingsheaders toe aan de response.
     *
     * HSTS en upgrade-insecure-requests alleen in productie en via HTTPS: anders blijft een
     * domein een jaar lang in de browser op https vastzitten.
     *
     * @param  Request  $request  de binnenkomende request
     * @param  Closure(Request): (Response)  $next  de volgende stap in de middleware-keten
     * @return Response de response met de extra headers
     */
    public function handle(Request $request, Closure $next): Response
    {
        $response = $next($request);

        $response->headers->set('Content-Security-Policy', $this->contentSecurityPolicy($request));
        $response->headers->set('X-Content-Type-Options', 'nosniff');
        $response->headers->set('X-Frame-Options', 'SAMEORIGIN');
        $response->headers->set('Referrer-Policy', 'strict-origin-when-cross-origin');
        $response->headers->set('Permissions-Policy', 'camera=(), microphone=(), geolocation=(), payment=(), usb=()');
        $response->headers->set('Cross-Origin-Opener-Policy', 'same-origin');
        $response->headers->remove('X-Powered-By');

        if ($request->isSecure() && app()->isProduction()) {
            $response->headers->set('Strict-Transport-Security', 'max-age=31536000');
        }

        return $response;
    }

    /**
     * Bouwt de waarde van de header Content-Security-Policy.
     *
     * @param  Request  $request  de binnenkomende request
     * @return string de policy, bv. "default-src 'self'; script-src ..."
     */
    private function contentSecurityPolicy(Request $request): string
    {
        $directives = collect(self::CONTENT_SECURITY_POLICY)
            ->map(fn (array $sources, string $directive): string => $directive.' '.implode(' ', $sources));

        if ($request->isSecure() && app()->isProduction()) {
            $directives->push('upgrade-insecure-requests');
        }

        return $directives->implode('; ');
    }
}
