// The dates of the calendar flow, from the clock of the computer that runs Maestro. An emulator takes its time zone from
// that computer. Each date is written the ways the app shows it.
const weekdays = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday']
const months = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
]
const now = new Date()

function day(offset) {
  const date = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offset)
  const weekday = weekdays[date.getDay()]
  const long = date.getDate() + ' ' + months[date.getMonth()] + ' ' + date.getFullYear()
  return {
    month: weekday + ' ' + long,
    list: weekday + ', ' + long,
    title: months[date.getMonth()] + ' ' + date.getFullYear(),
    short: months[date.getMonth()].slice(0, 3) + ' ' + date.getDate() + ', ' + date.getFullYear(),
  }
}

output.today = day(0)
output.day1 = day(1)
output.day2 = day(2)
output.day3 = day(3)
