import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;


public class LibraryBookTracker {
    //using (static) shared fields here to make them shared between both threads

    static int validRecordsProcessed = 0; //number of books processed successfully
    static int searchResults = 0; //number of book search operation
    static int booksAdded = 0; //number of book add operation
    static int errorsEncountered = 0;//number of errors encountered

    static Path catalogPath = null; 
    static List<Book> catalog=new ArrayList<>();
    static Exception fatalException  = null;

    /*Thread(1): inner class that implements the interface runnable
    *valides the filename, create file if not exist
    *reads everyline and parses the Book objects
    */
    static class FileReaderThread implements Runnable{
            private final String fileName;

            /**
             * constructor to initialize the attributes
             * @param fileName 
             */
            FileReaderThread(String fileName){
                this.fileName = fileName;
            }
            @Override
            public void run(){
                System.out.println("FileReader Thread started...");
                //validates the file extension
                try{
                   if (!fileName.endsWith(".txt")) {  
                    throw new InvalidFileNameException("Catalog file must end with .txt");
                   }
                catalogPath = Paths.get(fileName); //converts the filename into a path object
                createFileIfMissing(catalogPath); //auto-create parent directories and file if they do not exist
                //opens the file and reads line by line
                try (BufferedReader br = Files.newBufferedReader(catalogPath, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.trim().isEmpty()) continue; //skips the empty lines
                        try {
                            Book b = parseLine(line);
                            catalog.add(b); //adds the book to the shared catalog list after parsing it
                            validRecordsProcessed++;
                        } catch (BookCatalogException e) {
                            logError(catalogPath, "INVALID LINE: \"" + line + "\"", e);
                            errorsEncountered++;
                        }
                    }
                }
            } catch (Exception e) {
                fatalException = e; //store the exception so the main can report it
                    }
                    finally {
                    System.out.println("FileReader Thread finished.");
                    }   
                }
            }

    /* Thread(2): 
    *starts ONLY when Thread(1) is completed
    *receives arg[1] and decides the operation to be performed (add,search by isbn, search by keyword)
     */
    static class OperationAnalyzerThread implements Runnable {
        private final String operation; //receives arg[1] from the main
        OperationAnalyzerThread(String operation) {
            this.operation = operation;
        }
        @Override
        public void run(){
            System.out.println("OperationAnalyzer Thread started...");
            try{
                //search by isbn
                if (fatalException != null){
                System.out.println("OperationAnalyzer skipped because FileReader failed.");
                return; //if Thread(1) already failed, do nothing
                    } 
                if (isIsbn(operation)) {
                    List<Book> matches = searchByIsbn(catalog, operation.trim());
                    if (matches.size() > 1) {
                        throw new DuplicateISBNException("More than one book found with ISBN: " + operation.trim());
                    }
                    printHeader();
                    if (matches.size()==1) {
                        printBook(matches.get(0));
                        searchResults=1;
                    } else {
                        searchResults=0;
                    }
            }
            //add new book
            else if (checkFormat(operation)) {
                    try {
                        Book newBook = parseLine(operation);
                        catalog.add(newBook);
                        booksAdded = 1;

                        catalog.sort(Comparator.comparing(b -> b.getTitle().toLowerCase()));
                        writeCatalog(catalogPath, catalog);

                        printHeader();
                        printBook(newBook);
                    } catch (BookCatalogException e) {
                        logError(catalogPath, "INVALID OPERATION ARG: \"" + operation + "\"", e);
                        errorsEncountered++;
                        System.out.println("Error: " + e.getMessage());
                    }
        }
        //looks like a record but wrong format
        else if (operation.contains(":")) {
                    MalformedBookEntryException e = new MalformedBookEntryException(
                            "Operation argument looks like a record but is not in title:author:isbn:copies format.");
                    logError(catalogPath, "INVALID OPERATION ARG: \"" + operation + "\"", e);
                    errorsEncountered++;
                    System.out.println("Error: " + e.getMessage());
        }
        //search by keyword
        else {
                    String keyword = operation.trim();
                    if (keyword.isEmpty()) {
                        MalformedBookEntryException e = new MalformedBookEntryException("Title keyword is empty.");
                        logError(catalogPath, "INVALID OPERATION ARG: \"" + operation + "\"", e);
                        errorsEncountered++;
                        System.out.println("Error: " + e.getMessage());
                    } else {
                        List<Book> matches = searchByKeyword(catalog, keyword);
                        printHeader();
                        for (Book b : matches) printBook(b);
                        searchResults = matches.size();
                    }
                }
            }
            catch (BookCatalogException e) {
                if (catalogPath != null) logError(catalogPath, "RUNTIME ERROR", e);
                errorsEncountered++;
                System.out.println("Error: " + e.getMessage());
            } catch (IOException e) {
                errorsEncountered++;
                System.out.println("I/O Error: " + e.getMessage());
            }
            finally {
            System.out.println("OperationAnalyzer Thread finished.");
            }
        }
    }  
    public static void main(String[] args) {

        try {
            //args length check
            if (args.length < 2) {
                throw new InsufficientArgumentsException(
                        "Missing arguments. Usage: java LibraryBookTracker <catalogFile.txt> <operationArgument>");
            }

            //Thread(1)
            Thread fileThread = new Thread(new FileReaderThread(args[0]));
            fileThread.start();
            fileThread.join(); //wait for the thread to finish

            //Thread(2)
            Thread opThread = new Thread(new OperationAnalyzerThread(args[1]));
            opThread.start();
            opThread.join();

            //re-throw any fatal exception captured inside a thread
            if (fatalException != null) {
                throw fatalException;
            }
        }
        catch (BookCatalogException e) {
            if (catalogPath != null) logError(catalogPath, "RUNTIME ERROR", e);
            errorsEncountered++;
            System.out.println("Error: " + e.getMessage());

        } catch (IOException e) {
            errorsEncountered++;
            System.out.println("I/O Error: " + e.getMessage());

        } catch (InterruptedException e) {
            errorsEncountered++;
            System.out.println("Thread interrupted: " + e.getMessage());
            Thread.currentThread().interrupt();

        } catch (Exception e) {
            errorsEncountered++;
            System.out.println("Error: " + e.getMessage());

        //always excuted
        } finally {
            System.out.println("\nStatistics: ");
            System.out.println("Valid records processed: " + validRecordsProcessed);
            System.out.println("Search results: "         + searchResults);
            System.out.println("Books added: "            + booksAdded);
            System.out.println("Errors encountered: "     + errorsEncountered);
            System.out.println("Thank you for using the Library Book Tracker.");
        }
    }
            
    /**
     * Take line and split it into four part
     * @param line the input line from the file
     * @return Book with valid fields
     * @throws MalformedBookEntryException when the line is empty or incomplete or have invalid fields
     * @throws InvalidISBNException when the ISBN is invalid (propagated from the Book constructor)
     */
    public static Book parseLine(String line) throws MalformedBookEntryException,InvalidISBNException{
        if (line==null||line.trim().isEmpty()) {
            throw new MalformedBookEntryException("Empty book entry line.");
        }
        String [] fields=line.split(":");
        if(fields.length!=4){
            throw new MalformedBookEntryException("Invalid book line. Each book must be in the format title:author:isbn:copies");
        }
        String title=fields[0].trim();
        String author=fields[1].trim();
        String isbn=fields[2].trim();
        String copiesAsString=fields[3].trim();
        int copies;
        try{
            copies=Integer.parseInt(copiesAsString);
            //converting the copies value extracted from the line (as String) into int because copies is defined as int in the Book class
        }
        catch(NumberFormatException e){ //to accept only copies as numeric entry
            throw new MalformedBookEntryException("Copies must be an integer and greater than zero.");
        }
        Book book=new Book(title, author, isbn, copies);
        return book;
}
    /**
     * Checking if the arg[1] is an isbn (for the searching operation)
     * @param entry the string to check
     * @return true if the string is a valid ISBN, false if it is not valid
     */
    public static boolean isIsbn(String entry){
        return (entry!=null)&&entry.trim().matches("[0-9]{13}");
    }
    
    /**
     * Checks if the input string follows the basic book record structure (title:author:isbn:copies).
     * @param entry the string to be checked
     * @return true if the string contains four parts separated by ':', else false
     */
    public static boolean checkFormat(String entry){
    if (entry == null) return false;
    String trimmed = entry.trim();
    if (trimmed.isEmpty()) return false;
    String[] parts = trimmed.split(":");
    return parts.length == 4;
    }

    /**
    * Searches the catalog for books whose titles contain the given keyword. It is case-insensitive.
    * @param catalog the list of books
    * @param keyword the title keyword to search for
    * @return a list of matching books
    */
    public static List<Book> searchByKeyword(List<Book> catalog, String keyword){
        String k=keyword.toLowerCase();
        List<Book> result=new ArrayList<>();
        for (Book b:catalog){
            if (b.getTitle().toLowerCase().contains(k)){
                result.add(b);
            }
        }
        return result;
    }

    /**
    * Searches the catalog for books matching the given ISBN.
    * @param catalog the list of books
    * @param isbn the ISBN to search for
    * @return result (matching ISBN) 
    */
    public static List<Book> searchByIsbn(List<Book> catalog, String isbn){
        List<Book> result=new ArrayList<>();
        for (Book b:catalog){
            if (b.getIsbn().equals(isbn)){
                result.add(b);
            }
        }
        return result;
    }
    
    /**
    * Ensures that the catalog file and its parent directories exist.
    * If the parent directory does not exist, it will be created.
    * If the catalog file does not exist, an empty file will be created.
    * @param catalogPath the path to the catalog file
    * @throws IOException if an I/O error occurs during file or directory creation
    */
    public static void createFileIfMissing(Path catalogPath)throws IOException{
        Path parent=catalogPath.getParent();
        if (parent!=null&&!Files.exists(parent)){
            /*Create the parent directories if the catalog file has a parent directory
            and that directory does not already exist*/
            Files.createDirectories(parent);
        }
        if (!Files.exists(catalogPath)){
            Files.createFile(catalogPath); //create empty catalog file
        }
    }
    /**
    * Writes all books from the catalog list into the specified file.
    * The existing file content is cleared before writing.
    * Each book is written on a separate line in the required format.
    * @param catalogPath the path to the catalog file
    * @param catalog the list of books to be written
    * @throws IOException if an I/O error occurs during writing
    */
     public static void writeCatalog(Path catalogPath, List<Book> catalog) throws IOException{
        try (BufferedWriter bw = Files.newBufferedWriter( 
                catalogPath, StandardCharsets.UTF_8,
                StandardOpenOption.TRUNCATE_EXISTING)) 
                {
            for (Book b:catalog) {
                bw.write(toCatalogLine(b));
                bw.newLine();
            }
        }
    }
    /**
     * Write the books in the following format (Title:Author:ISBN:Copies)
     * @param b the book to be written 
     * @return formatted String that repesent the book fields
     */
     public static String toCatalogLine(Book b){
        return b.getTitle()+":"+b.getAuthor()+":"+b.getIsbn()+":"+b.getCopies();
    }

    public static void logError(Path catalogPath, String errorText, Exception e) {
        try {
            Path dir = (catalogPath.getParent() == null) ? Paths.get(".") : catalogPath.getParent();//to put the error log with the catalog in the same place
            Path logPath = dir.resolve("errors.log");

            String timeStamp = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME); //create a timestamp
            String entry = "[" + timeStamp + "] " + errorText + " - "
                    + e.getClass().getSimpleName() + ": " + e.getMessage();

            try (BufferedWriter w = Files.newBufferedWriter(
                    logPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                w.write(entry);
                w.newLine();
            }
        } catch (IOException ignored) {
        }
    }
    /**
     * Print a header line with column names.
     */
    public static void printHeader() {
        System.out.println();
        System.out.printf("%-30s %-20s %-15s %5s%n", "Title", "Author", "ISBN", "Copies");
    }
    /**
     * Print all books in neatly aligned columns
     * @param b the book to be printed
     */
    public static void printBook(Book b){
        System.out.printf("%-30s %-20s %-15s %5d%n",
                fit(b.getTitle(), 30),
                fit(b.getAuthor(), 20),
                fit(b.getIsbn(), 15),
                b.getCopies());
    }
    /**
    * Ensures that the given string does not exceed the specified width.
    * If the string is longer than the allowed width, it is truncated.
    * It helps maintain aligned column formatting when printing.
    * @param s the string to be adjusted
    * @param maxLength the maximum allowed length
    * @return the original string if within limit, otherwise a truncated version
    */
    public static String fit(String s, int maxLength){
        if (s==null) return "";
        String t=s.trim();
        if (t.length()<=maxLength) return t;
        return t.substring(0, maxLength);
    }
}
