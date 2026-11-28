namespace app {
int main() { return 1; }
}
struct Runner {
    int main() { return 2; }
};
int Runner::main() { return 3; }
extern "C" {
void helper() {}
}
int main(int argc, char** argv) {
    return 0;
}
