import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;

// ---------------------------
// Main Application
// ---------------------------
public class SmartOfficeApp {
    public static void main(String[] args) {
        ConsoleUI ui = new ConsoleUI();
        ui.start();
    }
}

// ---------------------------
// Console UI and command parsing
// ---------------------------
class ConsoleUI {
    private final Scanner scanner = new Scanner(System.in);
    private final OfficeManager office = OfficeManager.getInstance();
    private final CommandInvoker invoker = new CommandInvoker();
    private final UserManager userManager = UserManager.getInstance();
    private final Logger logger = Logger.getLogger("SmartOfficeApp");

    ConsoleUI() { logger.setLevel(Level.INFO); }

    void start() {
        printHeader();

        // User registration/login before main loop
        while (!userManager.isAuthenticated()) {
            System.out.println("Please register or login to continue.");
            System.out.print("Command (register/login): ");
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) continue;

            String[] tokens = line.split(" ");
            String cmd = tokens[0].toLowerCase();

            switch (cmd) {
                case "register":
                    if (tokens.length < 3) System.out.println("Usage: register <username> <password>");
                    else { userManager.addUser(tokens[1], tokens[2]); System.out.println("User " + tokens[1] + " registered successfully."); }
                    break;
                case "login":
                    if (tokens.length < 3) System.out.println("Usage: login <username> <password>");
                    else {
                        boolean ok = userManager.authenticate(tokens[1], tokens[2]);
                        System.out.println(ok ? "Login successful as " + tokens[1] : "Login failed.");
                    }
                    break;
                default: System.out.println("Unknown command. Use register/login.");
            }
        }

        System.out.println("Authentication complete. You can now use the system.\n");

        // Main command loop
        while (true) {
            System.out.print("> ");
            if (!scanner.hasNextLine()) break;
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) continue;
            if (line.equalsIgnoreCase("exit")) { System.out.println("Exiting. Goodbye!"); office.shutdown(); break; }
            handle(line);
        }
    }

    private void printHeader() {
        System.out.println("Smart Office Console Application");
        System.out.println("Type 'help' for commands. Authentication required for config and booking.");
    }

    private void handle(String line) {
        String[] tokens = splitCmd(line);
        String cmd = tokens[0].toLowerCase();
        try {
            switch (cmd) {
                case "help": printHelp(); break;
                case "login": handleLogin(tokens); break;
                case "logout": userManager.logout(); System.out.println("Logged out."); break;
                case "config": requireAuth(); handleConfig(tokens); break;
                case "block": requireAuth(); handleBlock(tokens); break;
                case "cancel":
                case "cancelroom":
                case "cancelbooking": requireAuth(); handleCancel(tokens); break;
                case "add": handleAddOccupant(tokens); break;
                case "stats": printStats(); break;
                default: System.out.println("Unknown command. Type 'help'."); break;
            }
        } catch (IllegalArgumentException ex) {
            System.out.println("Error: " + ex.getMessage());
        } catch (Exception ex) {
            System.out.println("Unexpected error: " + ex.getMessage());
        }
    }

    private String[] splitCmd(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuote = false;
        for (char c : line.toCharArray()) {
            if (c == '"') { inQuote = !inQuote; continue; }
            if (c == ' ' && !inQuote) { if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); } }
            else cur.append(c);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    private void printHelp() {
        System.out.println("Commands:");
        System.out.println("  register <username> <password>");
        System.out.println("  login <username> <password>");
        System.out.println("  logout");
        System.out.println("  config room count <n>");
        System.out.println("  config room max capacity <roomId> <capacity>");
        System.out.println("  block room <roomId> <HH:mm> <minutes>");
        System.out.println("  cancel room <roomId>");
        System.out.println("  add occupant <roomId> <count>");
        System.out.println("  stats");
        System.out.println("  exit");
    }

    private void handleLogin(String[] tokens) {
        if (tokens.length < 3) { System.out.println("Usage: login <username> <password>"); return; }
        boolean ok = userManager.authenticate(tokens[1], tokens[2]);
        System.out.println(ok ? "Login successful as " + tokens[1] : "Login failed.");
    }

    private void requireAuth() { if (!userManager.isAuthenticated()) throw new IllegalArgumentException("You must login to perform this action."); }

    private void handleConfig(String[] tokens) {
        if (tokens.length < 4) { System.out.println("Invalid config command."); return; }
        if (tokens[1].equalsIgnoreCase("room") && tokens[2].equalsIgnoreCase("count")) {
            int n = Integer.parseInt(tokens[3]);
            office.configureRooms(n);
            System.out.println("Office configured with " + n + " meeting rooms:");
            for (int i = 1; i <= n; i++) System.out.println("Room " + i);
            return;
        }
        if (tokens[1].equalsIgnoreCase("room") && tokens[2].equalsIgnoreCase("max") && tokens[3].equalsIgnoreCase("capacity")) {
            if (tokens.length < 6) { System.out.println("Usage: config room max capacity <roomId> <capacity>"); return; }
            int roomId = Integer.parseInt(tokens[4]);
            int cap = Integer.parseInt(tokens[5]);
            office.setRoomCapacity(roomId, cap);
            System.out.println("Room " + roomId + " maximum capacity set to " + cap + ".");
            return;
        }
        System.out.println("Unknown config command. Type help.");
    }

    private void handleBlock(String[] tokens) {
        if (tokens.length < 5) { System.out.println("Usage: block room <roomId> <HH:mm> <minutes>"); return; }
        int roomId = Integer.parseInt(tokens[2]);
        LocalTime t = parseTime(tokens[3]);
        int mins = Integer.parseInt(tokens[4]);
        LocalDateTime start = combineWithToday(t);
        String user = userManager.getAuthenticatedUser();
        Command cmd = new BookRoomCommand(office, roomId, start, mins, user);
        new CommandInvoker().executeCommand(cmd);
    }

    private void handleCancel(String[] tokens) {
        if (tokens.length < 3) { System.out.println("Usage: cancel room <roomId>"); return; }
        int roomId = Integer.parseInt(tokens[2]);
        String user = userManager.getAuthenticatedUser();
        Command cmd = new CancelBookingCommand(office, roomId, user);
        new CommandInvoker().executeCommand(cmd);
    }

    private void handleAddOccupant(String[] tokens) {
        if (tokens.length < 4) { System.out.println("Usage: add occupant <roomId> <count>"); return; }
        int roomId = Integer.parseInt(tokens[2]);
        int count = Integer.parseInt(tokens[3]);
        Command cmd = new UpdateOccupancyCommand(office, roomId, count);
        new CommandInvoker().executeCommand(cmd);
    }

    private void printStats() { office.printUsageSummary(); }

    private LocalTime parseTime(String hhmm) {
        try { return LocalTime.parse(hhmm, DateTimeFormatter.ofPattern("H:mm")); }
        catch (DateTimeException ex) { throw new IllegalArgumentException("Time must be in HH:mm format"); }
    }

    private LocalDateTime combineWithToday(LocalTime time) {
        LocalDateTime dt = LocalDateTime.of(LocalDate.now(), time);
        if (dt.isBefore(LocalDateTime.now())) dt = dt.plusDays(1);
        return dt;
    }
}

// ---------------------------
// Command Pattern
// ---------------------------
interface Command { void execute(); }

class CommandInvoker { private final Deque<Command> history = new ArrayDeque<>(); void executeCommand(Command cmd) { cmd.execute(); history.push(cmd); } }
class BookRoomCommand implements Command { private final OfficeManager office; private final int roomId; private final LocalDateTime start; private final int durationMins; private final String user; BookRoomCommand(OfficeManager office, int roomId, LocalDateTime start, int durationMins, String user) { this.office = office; this.roomId = roomId; this.start = start; this.durationMins = durationMins; this.user = user; } public void execute() { office.bookRoom(roomId, start, durationMins, user); } }
class CancelBookingCommand implements Command { private final OfficeManager office; private final int roomId; private final String user; CancelBookingCommand(OfficeManager office, int roomId, String user) { this.office = office; this.roomId = roomId; this.user = user; } public void execute() { office.cancelBooking(roomId, user); } }
class UpdateOccupancyCommand implements Command { private final OfficeManager office; private final int roomId; private final int count; UpdateOccupancyCommand(OfficeManager office, int roomId, int count) { this.office = office; this.roomId = roomId; this.count = count; } public void execute() { office.updateOccupancy(roomId, count); } }

// ---------------------------
// Singleton Office Manager
// ---------------------------
class OfficeManager {
    private static final OfficeManager INSTANCE = new OfficeManager();
    private final Map<Integer, Room> rooms = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);
    public static OfficeManager getInstance() { return INSTANCE; }

    public synchronized void configureRooms(int n) {
        rooms.clear();
        for (int i = 1; i <= n; i++) {
            Room r = new Room(i);
            r.addObserver(new AnalyticsSensor());
            r.addObserver(new LightController());
            r.addObserver(new ACController());
            rooms.put(i, r);
        }
    }

    public void setRoomCapacity(int roomId, int capacity) { getRoomOrThrow(roomId).setCapacity(capacity); }
    public boolean bookRoom(int roomId, LocalDateTime start, int durationMinutes, String bookedBy) { return getRoomOrThrow(roomId).addBooking(start, durationMinutes, bookedBy, scheduler); }
    public boolean cancelBooking(int roomId, String requestedBy) { return getRoomOrThrow(roomId).cancelCurrentOrUpcomingBooking(requestedBy); }
    public void updateOccupancy(int roomId, int count) { getRoomOrThrow(roomId).updateOccupancy(count); }

    public void printUsageSummary() { 
        System.out.println("--- Room Usage Summary ---"); 
        if (rooms.isEmpty()) { System.out.println("No rooms configured."); return; } 
        for (Room r : rooms.values()) r.printStats(); 
    }

    public void shutdown() { scheduler.shutdownNow(); }

    private Room getRoomOrThrow(int roomId) {
        Room r = rooms.get(roomId);
        if (r == null) throw new IllegalArgumentException("Room " + roomId + " not configured.");
        return r;
    }
}

// ---------------------------
// Room and Booking (with Observer)
// ---------------------------
interface Observer { void update(Room room, int occupancyCount); }

class Room {
    private final int id; private volatile int capacity = 2; private volatile int occupancyCount = 0;
    private final List<Observer> observers = new CopyOnWriteArrayList<>();
    private final PriorityQueue<Booking> bookings = new PriorityQueue<>(Comparator.comparing(b -> b.start));
    private final Object bookingLock = new Object();
    private int totalBookings = 0; private long totalOccupiedMinutes = 0; private LocalDateTime lastOccupiedStart = null;

    Room(int id) { this.id = id; }
    public int getId() { return id; }
    public int getCapacity() { return capacity; }
    public void setCapacity(int c) { this.capacity = c; }
    public void addObserver(Observer o) { observers.add(o); }

    public void updateOccupancy(int count) {
        int prev = this.occupancyCount;
        this.occupancyCount = count;
        boolean nowOccupied = isOccupied();
        boolean wasOccupied = (prev >= 2);
        if (nowOccupied && !wasOccupied) lastOccupiedStart = LocalDateTime.now();
        if (!nowOccupied && wasOccupied && lastOccupiedStart != null) {
            long minutes = ChronoUnit.MINUTES.between(lastOccupiedStart, LocalDateTime.now());
            totalOccupiedMinutes += Math.max(0, minutes);
            lastOccupiedStart = null;
        }
        notifyObservers();
        System.out.println(isOccupied() ? "Room " + id + " is now occupied by " + count + " persons." : "Room " + id + " is now unoccupied.");
    }

    public boolean isOccupied() { return occupancyCount >= 2; }

    private void notifyObservers() { for (Observer o : observers) { try { o.update(this, occupancyCount); } catch (Exception ignored) {} } }

    public boolean addBooking(LocalDateTime start, int durationMinutes, String user, ScheduledExecutorService scheduler) {
        LocalDateTime end = start.plusMinutes(durationMinutes);
        Booking newB = new Booking(this.id, start, end, user);
        synchronized (bookingLock) {
            for (Booking b : bookings) if (b.overlaps(newB)) { System.out.println("Room " + id + " is already booked during this time."); return false; }
            bookings.add(newB); totalBookings++;
            scheduleAutoRelease(newB, scheduler);
            System.out.println("Room " + id + " booked by " + user + " from " + start.toLocalTime() + " to " + end.toLocalTime());
            return true;
        }
    }

    public boolean cancelCurrentOrUpcomingBooking(String requestedBy) {
        synchronized (bookingLock) {
            if (bookings.isEmpty()) { System.out.println("Room " + id + " is not booked."); return false; }
            Booking b = bookings.peek();
            if (b != null) { b.cancel(); bookings.remove(b); System.out.println("Booking for Room " + id + " cancelled."); return true; }
            System.out.println("Room " + id + " is not booked."); return false;
        }
    }

    private void scheduleAutoRelease(Booking booking, ScheduledExecutorService scheduler) {
        long delaySec = ChronoUnit.SECONDS.between(LocalDateTime.now(), booking.start.plusMinutes(Booking.AUTO_RELEASE_MINUTES));
        if (delaySec < 0) delaySec = 0;
        scheduler.schedule(() -> {
            synchronized (bookingLock) {
                if (booking.isCancelled()) return;
                if (!this.isOccupied() && bookings.contains(booking)) {
                    bookings.remove(booking);
                    booking.markReleasedAutomatically();
                    System.out.println("Booking for Room " + id + " released automatically.");
                    NotificationService.notifyUser(booking.bookedBy, "Your booking for room " + id + " was released automatically.");
                }
            }
        }, delaySec, TimeUnit.SECONDS);
    }

    public void printStats() { System.out.println("Room " + id + ": capacity=" + capacity + ", totalBookings=" + totalBookings + ", occupiedMinutes=" + totalOccupiedMinutes); }
}

class Booking {
    final int roomId; final LocalDateTime start; final LocalDateTime end; final String bookedBy;
    private volatile boolean cancelled = false; private ScheduledFuture<?> scheduledFuture;
    static final int AUTO_RELEASE_MINUTES = 5;
    Booking(int roomId, LocalDateTime start, LocalDateTime end, String bookedBy) { this.roomId = roomId; this.start = start; this.end = end; this.bookedBy = bookedBy; }
    boolean overlaps(Booking other) { return !(this.end.isEqual(other.start) || this.end.isBefore(other.start) || this.start.isAfter(other.end) || this.start.isEqual(other.end)); }
    void setScheduledFuture(ScheduledFuture<?> f) { this.scheduledFuture = f; }
    void cancel() { this.cancelled = true; if (scheduledFuture != null) scheduledFuture.cancel(false); }
    boolean isCancelled() { return cancelled; }
    void markReleasedAutomatically() { if (scheduledFuture != null) scheduledFuture.cancel(false); }
}

// ---------------------------
// Observers
// ---------------------------
class LightController implements Observer {
    private boolean isOn = false;
    public void update(Room room, int occupancyCount) {
        boolean shouldBeOn = occupancyCount >= 2;
        if (shouldBeOn && !isOn) { isOn = true; System.out.println("Lights for Room " + room.getId() + " turned ON."); }
        else if (!shouldBeOn && isOn) { isOn = false; System.out.println("Lights for Room " + room.getId() + " turned OFF."); }
    }
}

class ACController implements Observer {
    private boolean isOn = false;
    public void update(Room room, int occupancyCount) {
        boolean shouldBeOn = occupancyCount >= 2;
        if (shouldBeOn && !isOn) { isOn = true; System.out.println("AC for Room " + room.getId() + " turned ON."); }
        else if (!shouldBeOn && isOn) { isOn = false; System.out.println("AC for Room " + room.getId() + " turned OFF."); }
    }
}

class AnalyticsSensor implements Observer { public void update(Room room, int occupancyCount) { System.out.println("[Sensor] Room " + room.getId() + " occupancy changed to " + occupancyCount); } }

// ---------------------------
// Notification Service
// ---------------------------
class NotificationService { static void notifyUser(String user, String message) { System.out.println("[Notification] To=" + user + ": " + message); } }

// ---------------------------
// User & Authentication
// ---------------------------
class UserManager {
    private static final UserManager INSTANCE = new UserManager();
    private final Map<String, String> users = new ConcurrentHashMap<>();
    private volatile String authenticatedUser = null;
    private final Object authLock = new Object();
    private UserManager() {}
    public static UserManager getInstance() { return INSTANCE; }
    public void addUser(String username, String password) { users.put(username, password); }
    public boolean authenticate(String username, String password) {
        if (users.containsKey(username) && users.get(username).equals(password)) { synchronized (authLock) { authenticatedUser = username; } return true; }
        return false;
    }
    public boolean isAuthenticated() { return authenticatedUser != null; }
    public String getAuthenticatedUser() { return authenticatedUser; }
    public void logout() { authenticatedUser = null; }
}
