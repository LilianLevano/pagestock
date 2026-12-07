<?php

use Illuminate\Support\Facades\Http;

// Testaccount testadmin@test.com (rol READONLY_ADMIN): mag het adminpaneel zien, maar niets wijzigen

test('a read-only admin can open the admin pages', function () {
    Http::fake(['*/authors' => Http::response([['id' => 1, 'name' => 'George Orwell']])]);

    $this->withSession(['token' => 'jwt-token', 'role' => 'READONLY_ADMIN'])
        ->get('/admin/authors')
        ->assertOk()
        ->assertSee('George Orwell')
        ->assertSee('Testaccount: alleen lezen');
});

test('a read-only admin cannot change anything', function (string $method, string $uri) {
    Http::fake();

    $this->withSession(['token' => 'jwt-token', 'role' => 'READONLY_ADMIN'])
        ->from('/admin/authors')
        ->call($method, $uri, ['name' => 'Nieuwe auteur'])
        ->assertRedirect('/admin/authors')
        ->assertSessionHasErrors('error');

    // De request werd tegengehouden vóór de controller: de API werd niet aangeroepen
    Http::assertNothingSent();
})->with([
    'add an author' => ['POST', '/admin/authors'],
    'rename an author' => ['PUT', '/admin/authors/1'],
    'delete a book' => ['DELETE', '/admin/books/9780451524935'],
    'confirm a pickup' => ['PATCH', '/admin/reservations/1/pickup'],
    'make a reservation' => ['POST', '/reservations'],
]);

test('an admin can still change data', function () {
    Http::fake(['*/authors' => Http::response(['id' => 2, 'name' => 'Nieuwe auteur'], 201)]);

    $this->withSession(['token' => 'jwt-token', 'role' => 'ADMIN'])
        ->from('/admin/authors')
        ->post('/admin/authors', ['name' => 'Nieuwe auteur'])
        ->assertRedirect('/admin/authors')
        ->assertSessionHas('success');

    Http::assertSentCount(1);
});

test('a regular user cannot open the admin pages', function () {
    $this->withSession(['token' => 'jwt-token', 'role' => 'USER'])
        ->get('/admin/authors')
        ->assertForbidden();
});
