export class SaveError extends Error {
  status: number

  constructor(message: string, status = 400) {
    super(message)
    this.name = "SaveError"
    this.status = status
  }
}
