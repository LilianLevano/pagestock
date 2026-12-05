<?php

namespace App\Providers;

use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Facades\URL;
use Illuminate\Support\ServiceProvider;
use Illuminate\Support\Str;

class AppServiceProvider extends ServiceProvider
{
    /**
     * Register any application services.
     */
    public function register(): void
    {
        //
    }

    /**
     * Bootstrap any application services.
     */
    public function boot(): void
    {
        // Achter Cloudflare spreekt de container HTTP, maar de bezoeker gebruikt HTTPS: links altijd in https.
        URL::forceHttps(str_starts_with((string) config('app.url'), 'https://'));

        $this->configureRateLimiting();
    }

    /**
     * Beperkt hoe vaak een bezoeker een formulier kan versturen.
     *
     * - login: max. 5 pogingen per minuut voor hetzelfde e-mailadres vanaf hetzelfde IP
     *   (tegen het raden van een wachtwoord), en max. 20 per minuut per IP.
     * - forms (registratie, review, reservatie): max. 10 per minuut en 60 per uur, per ingelogde
     *   gebruiker (zijn token) of anders per IP.
     *
     * Bij overschrijding volgt 429 Too Many Requests.
     */
    private function configureRateLimiting(): void
    {
        RateLimiter::for('login', fn (Request $request): array => [
            Limit::perMinute(5)->by('login:'.Str::lower((string) $request->input('email')).'|'.$request->ip()),
            Limit::perMinute(20)->by('login-ip:'.$request->ip()),
        ]);

        RateLimiter::for('forms', function (Request $request): array {
            $visitor = session()->has('token')
                ? 'user:'.hash('sha256', (string) session('token'))
                : 'ip:'.$request->ip();

            return [
                Limit::perMinute(10)->by('minute:'.$visitor),
                Limit::perHour(60)->by('hour:'.$visitor),
            ];
        });
    }
}
