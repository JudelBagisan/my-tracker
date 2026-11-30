package com.mytracker.app

enum class AppDestination(val label: Int, val icon: Int) {
    Home(R.string.nav_home, R.drawable.ic_home),
    Expenses(R.string.nav_expenses, R.drawable.ic_expenses),
    Calendar(R.string.nav_calendar, R.drawable.ic_calendar),
    Insights(R.string.nav_insights, R.drawable.ic_insights),
    Shared(R.string.nav_shared, R.drawable.ic_shared),
}
