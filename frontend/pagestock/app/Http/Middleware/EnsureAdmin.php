<?php

namespace App\Http\Middleware;

use Closure;
use Illuminate\Http\Request;
use Symfony\Component\HttpFoundation\Response;
use Symfony\Component\HttpKernel\Exception\HttpException;

/**
 * Middleware die alleen beheerders doorlaat: de rollen ADMIN en READONLY_ADMIN.
 *
 * De rol komt uit de sessie (gezet bij het inloggen). Deze controle bepaalt alleen wat de
 * gebruiker te zien krijgt: de API controleert zelf opnieuw met hasRole("ADMIN").
 * Wordt altijd samen met {@see EnsureApiToken} gebruikt, binnen de groep /admin.
 *
 * READONLY_ADMIN (het testaccount testadmin@test.com) mag de adminpagina's bekijken, maar
 * {@see BlockReadOnlyWrites} houdt elke wijziging tegen.
 */
class EnsureAdmin
{
    /**
     * Laat de request door als de gebruiker een beheerder is, anders volgt een 403-pagina.
     *
     * @param  Request  $request  de binnenkomende request
     * @param  Closure  $next     de volgende stap in de middleware-keten
     * @return Response de response van de volgende stap
     *
     * @throws HttpException 403 als de rol in de sessie geen ADMIN of READONLY_ADMIN is
     */
    public function handle(Request $request, Closure $next): Response
    {
        if (! in_array(session('role'), ['ADMIN', 'READONLY_ADMIN'], true)) {
            abort(403);
        }

        return $next($request);
    }
}
