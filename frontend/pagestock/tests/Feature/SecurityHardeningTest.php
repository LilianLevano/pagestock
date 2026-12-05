<?php

use Illuminate\Http\Request;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Route;

beforeEach(function () {
    // Testroute die toont hoe Laravel de request ziet (IP, https, domein)
    Route::get('/_test/client', fn (Request $request): array => [
        'ip' => $request->ip(),
        'secure' => $request->isSecure(),
        'host' => $request->getHost(),
    ]);
});

afterEach(function () {
    Request::setTrustedHosts([]);
});

test('web pages carry the security headers', function () {
    $this->get('/login')
        ->assertOk()
        ->assertHeader('X-Content-Type-Options', 'nosniff')
        ->assertHeader('X-Frame-Options', 'SAMEORIGIN')
        ->assertHeader('Referrer-Policy', 'strict-origin-when-cross-origin')
        ->assertHeader('Cross-Origin-Opener-Policy', 'same-origin')
        ->assertHeaderMissing('Strict-Transport-Security');
});

test('the content security policy allows the tailwind cdn and nothing else', function () {
    $policy = $this->get('/login')->headers->get('Content-Security-Policy');

    expect($policy)
        ->toContain("default-src 'self'")
        ->toContain("script-src 'self' 'unsafe-inline' https://cdn.tailwindcss.com")
        ->toContain("style-src 'self' 'unsafe-inline'")
        ->toContain("frame-ancestors 'self'")
        ->toContain("object-src 'none'")
        ->not->toContain('unsafe-eval')
        ->not->toContain('upgrade-insecure-requests');
});

test('https responses in production enable HSTS and upgrade insecure requests', function () {
    app()['env'] = 'production';

    $response = $this->get('https://localhost/login')
        ->assertOk()
        ->assertHeader('Strict-Transport-Security', 'max-age=31536000');

    expect($response->headers->get('Content-Security-Policy'))->toContain('upgrade-insecure-requests');
});

test('forwarded headers are trusted from cloudflare and the docker network', function (string $proxyIp) {
    $this->withServerVariables(['REMOTE_ADDR' => $proxyIp])
        ->withHeaders(['X-Forwarded-For' => '198.51.100.7', 'X-Forwarded-Proto' => 'https'])
        ->getJson('/_test/client')
        ->assertExactJson(['ip' => '198.51.100.7', 'secure' => true, 'host' => 'localhost']);
})->with([
    'cloudflared container' => '172.18.0.3',
    'cloudflared on the server' => '127.0.0.1',
    'cloudflare edge' => '104.16.0.10',
    'cloudflare edge over ipv6' => '2606:4700::1',
]);

test('forwarded headers from any other address are ignored', function () {
    $this->withServerVariables(['REMOTE_ADDR' => '203.0.113.9'])
        ->withHeaders(['X-Forwarded-For' => '198.51.100.7', 'X-Forwarded-Proto' => 'https'])
        ->getJson('/_test/client')
        ->assertExactJson(['ip' => '203.0.113.9', 'secure' => false, 'host' => 'localhost']);
});

test('a trusted proxy cannot change the host through X-Forwarded-Host', function () {
    $this->withServerVariables(['REMOTE_ADDR' => '172.18.0.3'])
        ->withHeaders(['X-Forwarded-Host' => 'evil.example'])
        ->getJson('/_test/client')
        ->assertJsonPath('host', 'localhost');
});

test('requests for a host other than the app url are rejected in production', function () {
    app()['env'] = 'production';
    config(['app.url' => 'https://pagestock.lilianlevano.com']);

    $this->get('https://pagestock.lilianlevano.com/login')->assertOk();
    $this->get('https://evil.example/login')->assertBadRequest();
});

test('links are generated in https when the app url is https', function () {
    config(['app.url' => 'https://pagestock.lilianlevano.com']);
    (new App\Providers\AppServiceProvider(app()))->boot();

    expect(route('login'))->toStartWith('https://');
});

test('forms that write data are throttled', function (string $method, string $uri, string $limiter) {
    $route = Route::getRoutes()->match(Request::create($uri, $method));

    expect($route->gatherMiddleware())->toContain('throttle:'.$limiter);
})->with([
    'login' => ['POST', '/login', 'login'],
    'register' => ['POST', '/register', 'forms'],
    'review' => ['POST', '/books/9780451524935/reviews', 'forms'],
    'reservation' => ['POST', '/reservations', 'forms'],
]);

test('a visitor cannot keep guessing the password of an account', function () {
    // De API weigert elke login (verkeerd wachtwoord)
    Http::fake(['*' => Http::response(['message' => 'Unauthorized'], 401)]);

    foreach (range(1, 5) as $attempt) {
        $this->post('/login', ['email' => 'admin@gmail.com', 'password' => 'wrong-'.$attempt])
            ->assertRedirect();
    }

    $this->post('/login', ['email' => 'admin@gmail.com', 'password' => 'wrong-6'])
        ->assertTooManyRequests();
});

test('a correct login still works', function () {
    Http::fake(['*/auth/login' => Http::response(['token' => 'jwt-token', 'role' => 'USER'])]);

    $this->post('/login', ['email' => 'user@gmail.com', 'password' => 'user1234'])
        ->assertRedirect(route('catalog.index'))
        ->assertSessionHas('token', 'jwt-token');
});
