<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;

/**
 * Middleware die het testaccount met de rol READONLY_ADMIN niets laat wijzigen.
 *
 * Alleen lezen (GET) mag. Elke andere request (formulier verzonden met POST, PUT, PATCH of
 * DELETE) wordt tegengehouden vóór de controller de API aanroept, met een duidelijke melding.
 * De echte beveiliging zit in Spring: de API weigert die requests sowieso met 403. Deze
 * middleware zorgt alleen voor een begrijpelijke melding in plaats van "Access Denied".
 *
 * Staat op de groep met {@see EnsureApiToken} in routes/web.php, zodat ook nieuwe routes in die
 * groep automatisch beschermd zijn.
 */
class BlockReadOnlyWrites
{
    /**
     * Laat de request door, behalve een schrijfactie van een READONLY_ADMIN: die gaat terug naar
     * de vorige pagina met een foutmelding.
     *
     * @param  Request  $request  de binnenkomende request
     * @param  Closure  $next     de volgende stap in de middleware-keten
     * @return Response de response van de volgende stap, of een redirect naar de vorige pagina
     */
    public function handle(Request $request, Closure $next): Response
    {
        // isMethodSafe(): true voor de methodes die niets wijzigen, zoals GET
        if (session('role') === 'READONLY_ADMIN' && ! $request->isMethodSafe()) {
            return back()
                ->withErrors(['error' => 'Dit testaccount heeft alleen leesrechten: je kan niets wijzigen.'])
                ->withInput();
        }

        return $next($request);
    }
}
