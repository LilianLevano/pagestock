<?php

namespace App\View\Components;

use Closure;
use Illuminate\Contracts\View\View;
use Illuminate\View\Component;

class Navigation extends Component
{
    /** True voor ADMIN en READONLY_ADMIN: zij zien de adminlinks. */
    public bool $isAdmin;

    /** True voor het testaccount READONLY_ADMIN, dat het adminpaneel alleen mag bekijken. */
    public bool $readOnly;

    /**
     * Leest de rol uit de sessie (gezet bij het inloggen).
     */
    public function __construct()
    {
        $this->isAdmin = in_array(session('role'), ['ADMIN', 'READONLY_ADMIN'], true);
        $this->readOnly = session('role') === 'READONLY_ADMIN';
    }

    /**
     * Get the view / contents that represent the component.
     */
    public function render(): View|Closure|string
    {
        return view('components.navigation');
    }
}
