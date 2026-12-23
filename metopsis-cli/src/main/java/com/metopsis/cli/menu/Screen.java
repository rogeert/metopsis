package com.metopsis.cli.menu;

/** One screen of the menu. */
interface Screen {

    Page draw();

    void onKey(Key key);

    /** Called when the list of jobs is new. */
    default void onJobs() {}
}
